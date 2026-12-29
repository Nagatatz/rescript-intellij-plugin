import assert from "node:assert/strict"
import { spawnSync } from "node:child_process"
import { copyFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import { test } from "node:test"
import { pathToFileURL } from "node:url"
import { stripVTControlCharacters } from "node:util"

const samples = dirname(import.meta.dirname)
const version = "12.2.0"

function command(cwd, executable, args, expectedExit = 0) {
  const result = spawnSync(executable, args, {
    cwd,
    encoding: "utf8",
    env: { ...process.env, RAYON_NUM_THREADS: "1" },
    timeout: 120_000,
  })
  if (result.error) throw result.error
  const log = stripVTControlCharacters(result.stdout + result.stderr).trim()
  assert.equal(result.status, expectedExit, [executable, ...args].join(" ") + "\n" + log)
  return log
}

function copy(source, target, files) {
  for (const file of files) {
    mkdirSync(dirname(join(target, file)), { recursive: true })
    copyFileSync(join(source, file), join(target, file))
  }
}

function project(t, name, files) {
  const root = mkdtempSync(join(tmpdir(), "rescript-" + name + "-"))
  t.after(() => rmSync(root, { recursive: true, force: true }))
  copy(join(samples, name), root, ["package.json", ...files])
  copyFileSync(join(import.meta.dirname, "locks", name + ".json"), join(root, "package-lock.json"))
  command(root, "npm", ["ci", "--ignore-scripts", "--include=dev", "--include=optional",
    "--prefer-offline", "--no-fund", "--no-audit"])
  const compiler = join(root, "node_modules/rescript/cli/rescript.js")
  const actual = command(root, process.execPath, [compiler, "--version"])
  assert.equal(actual, "rescript " + version)
  t.diagnostic(`${name} • ${actual} • Node ${process.version} • ${process.platform} ${process.arch}`)

  function build(dir, expectedExit = 0, ...diagnostics) {
    const log = command(dir, process.execPath, [compiler, "build"], expectedExit)
    if (!diagnostics.length) assert.doesNotMatch(log, /Warning number|WARN:/)
    for (const pattern of diagnostics) assert.match(log, pattern)
    // The pinned 12.2 compiler can leave its PID file after a diagnostic exit.
    // This fixture is private to this test and spawnSync has observed the child exit.
    if (expectedExit !== 0) rmSync(join(dir, "lib/rescript.lock"), { force: true })
    if (diagnostics.length) {
      t.diagnostic(`Expected compiler diagnostic (exit ${expectedExit})\n` + log.replaceAll(root, "<" + name + ">"))
    }
  }
  return { root, build }
}

function edit(file, before, after) {
  const source = readFileSync(file, "utf8")
  assert.equal(source.split(before).length, 2, "Expected one occurrence of " + before)
  writeFileSync(file, source.replace(before, after))
}

function generated(dir, name) {
  return import(pathToFileURL(join(dir, "lib/es6/src", name + ".bs.js")))
}

// Each directory has its own compiler cache and JS output. Only npm dependencies are shared.
test("main", async t => {
  const { root, build } = project(t, "main", [])
  function fixture(name, ...sources) {
    const dir = join(root, name)
    copy(join(samples, "main"), dir, ["package.json", "rescript.json", ...sources.map(f => "src/" + f)])
    return dir
  }

  const directory = ["ImpactSamples.res", "UserDirectory.res", "UserDirectory.resi"]
  const valid = fixture("valid", ...directory, "CoverageSamples.res", "FlowSamples.res",
    "HoogleSearchSamples.res", "NarrowingSamples.res", "InteropSamples.res")
  build(valid)

  await t.test("cross-file records, public lookup and absent users", async () => {
    const users = await generated(valid, "ImpactSamples")
    const api = await generated(valid, "UserDirectory")
    assert.equal(users.userCount(users.allUsers), 2)
    const index = api.make(users.allUsers)
    assert.equal(api.greeting(index, 1), "Hello, Alice")
    assert.equal(api.greeting(index, 2), "Hello, Bob")
    assert.equal(api.greeting(index, 0), undefined)
    assert.equal(api.greeting(api.make([]), 1), undefined)
    assert.equal("find" in api, false)
  })

  await t.test("lookup agrees with the first match for all small directories", async () => {
    const { alice, bob } = await generated(valid, "ImpactSamples")
    const { make, greeting } = await generated(valid, "UserDirectory")
    const users = [alice, bob, { id: alice.id, name: "Zoë" }]
    const lists = [[], ...users.map(u => [u]), ...users.flatMap(a => users.map(b => [a, b]))]
    for (const entries of lists) {
      const index = make(entries)
      for (const id of [-1, 0, 1, 2]) {
        const first = entries.find(user => user.id === id)
        const expected = first && "Hello, " + first.name
        assert.equal(greeting(index, id), expected, JSON.stringify({ entries, id }))
      }
    }
  })

  await t.test("inferred and annotated functions compose across integer boundaries", async () => {
    const { inferredFn, annotatedFn } = await generated(valid, "CoverageSamples")
    assert.equal(annotatedFn(inferredFn(-3)), -4)
    assert.equal(inferredFn(2147483647), -2147483648)
  })

  await t.test("all directions and both branches of the nested light switch", async () => {
    const { opposite, stepLight } = await generated(valid, "FlowSamples")
    const directions = ["North", "South", "East", "West"]
    assert.deepEqual(directions.map(opposite), ["South", "North", "West", "East"])
    assert.deepEqual(directions.map(d => opposite(opposite(d))), directions)
    for (const blink of [true, false]) {
      assert.equal(stepLight("Red", blink), "Green")
      assert.equal(stepLight("Green", blink), "Yellow")
      assert.equal(stepLight("Yellow", blink), blink ? "Red" : "Yellow")
    }
  })

  await t.test("generic head, last and unwrap preserve zero, empty strings and nested options", async () => {
    const { head, last, unwrap } = await generated(valid, "HoogleSearchSamples")
    assert.equal(head([]), undefined)
    assert.equal(last([]), undefined)
    for (const value of [0, "", false, undefined]) {
      assert.equal(unwrap(head([value, 7])), value)
      assert.equal(unwrap(last([7, value])), value)
    }
    assert.throws(() => unwrap(head([])), { RE_EXN_ID: "Assert_failure" })
  })

  await t.test("mapResult transforms only the Ok branch", async () => {
    const { mapResult } = await generated(valid, "HoogleSearchSamples")
    assert.deepEqual(mapResult({ TAG: "Ok", _0: 2 }, x => x + 3), { TAG: "Ok", _0: 5 })
    const error = { TAG: "Error", _0: "rejected" }
    assert.deepEqual(mapResult(error, () => assert.fail("mapped an error")), error)
  })

  await t.test("payload narrowing and recursive expressions", async () => {
    const { label, $$eval: evaluate } = await generated(valid, "NarrowingSamples")
    assert.equal(label("Loading"), "(empty)")
    assert.equal(label({ TAG: "Loaded", _0: 0 }), "n = 0")
    assert.equal(label({ TAG: "Failed", _0: "timeout" }), "error: timeout")
    const num = n => ({ TAG: "Num", _0: n })
    const add = (x, y) => ({ TAG: "Add", _0: x, _1: y })
    assert.equal(evaluate(add(num(8), add(num(-4), num(3)))), 7)
  })

  await t.test("unsafe JS interop preserves the actual runtime value", async () => {
    const { coerced } = await generated(valid, "InteropSamples")
    assert.equal(coerced, "not really an int")
  })

  const variants = ["VariantSamples.res", "VariantUsage.res"]
  await t.test("original incomplete switch warns and traps on the missing cases", async () => {
    const dir = fixture("original", ...variants)
    build(dir, 0, /Warning number 8\s+.*VariantSamples\.res:/,
      /You forgot to handle a possible case here, for example:\s+\| Loaded\(_\) \| Failed\(_\)/)
    const sample = await generated(dir, "VariantSamples")
    const usage = await generated(dir, "VariantUsage")
    assert.equal(sample.render(usage.pending), "...")
    for (const value of [usage.successful, sample.failureValue]) {
      assert.throws(() => sample.render(value), { RE_EXN_ID: "Match_failure" })
    }
  })

  await t.test("strict switch fails, then handles both missing arms across files", async () => {
    const dir = fixture("strict", ...variants)
    const config = join(dir, "rescript.json")
    const settings = JSON.parse(readFileSync(config, "utf8"))
    settings.warnings = { error: "+8" }
    writeFileSync(config, JSON.stringify(settings))
    build(dir, 1, /Warning number 8 \(configured as error\)/, /VariantSamples\.res:/,
      /You forgot to handle a possible case/)
    const loading = '| Loading => "..."'
    edit(join(dir, "src/VariantSamples.res"), loading,
      loading + '\n  | Loaded(n) => Int.toString(n)\n  | Failed(e) => "error: " ++ e')
    build(dir)
    const sample = await generated(dir, "VariantSamples")
    const usage = await generated(dir, "VariantUsage")
    const states = [usage.pending, usage.successful, sample.failureValue]
    assert.deepEqual(states.map(usage.summarise), ["wait", "ok", "ng"])
    assert.deepEqual(states.map(sample.render), ["...", "7", "error: boom"])
  })

  await t.test("a private helper is inaccessible until the caller uses the public API", async () => {
    const dir = fixture("caller", ...directory)
    const file = join(dir, "src/Lookup.res")
    writeFileSync(file, "let answer = UserDirectory.find(UserDirectory.make(ImpactSamples.allUsers), 1)\n")
    build(dir, 1, /Lookup\.res:/, /The value find can't be found in UserDirectory/)
    edit(file, "UserDirectory.find", "UserDirectory.greeting")
    build(dir)
    assert.equal((await generated(dir, "Lookup")).answer, "Hello, Alice")
  })

  await t.test("the implementation must match its .resi result type", async () => {
    const dir = fixture("signature", ...directory)
    const file = join(dir, "src/UserDirectory.resi")
    edit(file, "option<string>", "option<int>")
    build(dir, 1, /UserDirectory\.res:/, /UserDirectory\.resi:/, /does not match the interface/,
      /option<string>/, /option<int>/)
    edit(file, "option<int>", "option<string>")
    build(dir)
    const { make, greeting } = await generated(dir, "UserDirectory")
    assert.equal(greeting(make([{ id: 9, name: "Zoë" }]), 9), "Hello, Zoë")
  })
})

test("monorepo", async t => {
  const files = [
    "pnpm-workspace.yaml",
    "packages/shared/package.json", "packages/shared/rescript.json",
    "packages/shared/src/Contact.res", "packages/shared/src/Contact.resi",
    "packages/ui/package.json", "packages/ui/rescript.json",
    "packages/ui/src/Hello.res", "packages/ui/src/Banner.res",
  ]
  const { root, build } = project(t, "monorepo", files)
  const ui = join(root, "packages/ui")
  const shared = join(root, "packages/shared")
  // Start a fresh module graph for each build, including imports from shared.
  function banner(dir) {
    return command(dir, process.execPath, ["--input-type=module", "--eval", `
      import { welcome } from "./lib/es6/src/Banner.bs.js"
      console.log(welcome("Ada", "Lovelace"))
    `])
  }

  await t.test("npm links both local workspaces and ui compiles the shared dependency", async () => {
    for (const name of ["shared", "ui"]) {
      assert.equal(realpathSync(join(root, "node_modules/@manual-test", name)),
        realpathSync(join(root, "packages", name)))
    }
    build(ui)
    const { greet } = await generated(ui, "Hello")
    assert.equal(greet("世界"), "Hello from ui, 世界")
    assert.equal(banner(ui), "Hello from ui, Ada Lovelace")
  })

  await t.test("ui cannot read a field hidden by the shared abstract type", context => {
    // A successful baseline build must never supply JS for the repaired caller.
    const isolated = project(context, "monorepo", files)
    const caller = join(isolated.root, "packages/ui")
    const file = join(caller, "src/Banner.res")
    const contact = "Shared.Contact.make(first, last)"
    const publicName = contact + "->Shared.Contact.fullName"
    edit(file, publicName, contact + ".first")
    isolated.build(caller, 1, /Banner\.res:/, /record field first/, /Shared\.Contact\.t/)
    assert.equal(existsSync(join(caller, "lib/es6/src/Banner.bs.js")), false)
    edit(file, contact + ".first", publicName)
    isolated.build(caller)
    assert.equal(banner(caller), "Hello from ui, Ada Lovelace")
  })

  await t.test("editing shared changes ui output on an incremental build", () => {
    edit(join(shared, "src/Contact.res"),
      'contact.first ++ " " ++ contact.last', 'contact.last ++ ", " ++ contact.first')
    build(ui)
    assert.equal(banner(ui), "Hello from ui, Lovelace, Ada")
  })
})
