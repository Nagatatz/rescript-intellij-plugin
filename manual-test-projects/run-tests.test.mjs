import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { integrationJobs } from "../.github/scripts/integration-paths.mjs";

// Exercise the CLI and npm without installing anything or modifying a developer's fixtures.
function fixture(t) {
  const root = mkdtempSync(join(tmpdir(), "sample runner "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const samples = join(root, "manual-test-projects");
  const compiler = join(samples, "automation");
  const lsp = join(samples, "lsp-code-actions");
  mkdirSync(compiler, { recursive: true });
  mkdirSync(lsp);
  copyFileSync(join(import.meta.dirname, "run-tests.mjs"), join(samples, "run-tests.mjs"));
  function stub(name) {
    const results = name === "compiler"
      ? ["ℹ main • rescript 12", "ℹ monorepo • rescript 12"]
      : ['Originals {"PASS":["01"]}', 'Controls {"PASS":["02c"]}'];
    return `import { test } from "node:test";
      for (const line of ${JSON.stringify(results)}) console.log(line);
      test("${name} called", () => {});
      process.exitCode = +process.env.${name.toUpperCase()};`;
  }
  writeFileSync(join(compiler, "run.mjs"), stub("compiler"));
  writeFileSync(join(lsp, "package.json"), JSON.stringify({ scripts: { test: "node check.mjs" } }));
  writeFileSync(join(lsp, "check.mjs"), stub("lsp"));
  function run(args = [], env = {}) {
    // Each child starts its own test run with a normal command-line reporter.
    const childEnv = { ...process.env, npm_config_offline: "true", COMPILER: "0", LSP: "0", ...env };
    delete childEnv.NODE_TEST_CONTEXT;
    return spawnSync(process.execPath, ["run-tests.mjs", ...args], {
      cwd: samples,
      encoding: "utf8",
      env: childEnv,
    });
  }
  return { run, samples, compiler, lsp };
}

test("both suites run and every nonzero exit fails the combined command", t => {
  const { run } = fixture(t);
  for (const COMPILER of ["0", "3"]) {
    for (const LSP of ["0", "7"]) {
      const result = run([], { COMPILER, LSP });
      assert.equal(result.status, COMPILER === "0" && LSP === "0" ? 0 : 1, result.stderr);
      assert.match(result.stdout, /compiler called.*lsp called/s);
      if (COMPILER !== "0") assert.match(result.stderr, /\[compiler\] Failed/);
      if (LSP !== "0") assert.match(result.stderr, /\[lsp\] Failed/);
    }
  }
});

test("each CI job runs just its requested suite and rejects invalid arguments", t => {
  const { run } = fixture(t);
  for (const name of ["compiler", "lsp"]) {
    const result = run([name]);
    assert.equal(result.status, 0, result.stderr);
    assert.deepEqual(result.stdout.match(/\w+ called/g), [`${name} called`]);
  }
  for (const args of [["unknown"], ["lsp", "compiler"]]) {
    assert.equal(run(args).status, 2);
  }
});

test("missing compiler or LSP inputs cannot produce a passing job", t => {
  const { run, compiler, lsp } = fixture(t);
  assert.equal(run(["lsp"], { PATH: "" }).status, 1);
  rmSync(compiler, { recursive: true });
  assert.equal(run(["compiler"]).status, 1);
  writeFileSync(join(lsp, "package.json"), "{}");
  const missing = run(["lsp"], { npm_config_if_present: "true" });
  assert.equal(missing.status, 1);
  assert.match(missing.stderr, /\[lsp\] Failed \(exit /);
  rmSync(lsp, { recursive: true });
  assert.equal(run(["lsp"]).status, 1);
});

test("empty and partially skipped runs fail even when Node exits successfully", t => {
  const { run, compiler } = fixture(t);
  const file = join(compiler, "run.mjs");
  const valid = readFileSync(file, "utf8");
  writeFileSync(file, "");
  const empty = run(["compiler"]);
  assert.equal(empty.status, 1);
  assert.match(empty.stderr, /expected completed tests/);
  writeFileSync(file, valid + 'test.skip("missing");');
  const result = run(["compiler"]);
  assert.equal(result.status, 1);
  assert.match(result.stderr, /1 passed, 1 incomplete/);
});

test("CI rejects a skipped runner test even when all other tests pass", t => {
  const { run, samples } = fixture(t);
  const file = join(samples, "run-tests.test.mjs");
  const valid = 'import { test } from "node:test"; test("ok", () => {});';
  writeFileSync(file, valid);
  assert.equal(run(["runner"]).status, 0);
  writeFileSync(file, valid + 'test.skip("missing");');
  const result = run(["runner"]);
  assert.equal(result.status, 1);
  assert.match(result.stderr, /1 passed, 1 incomplete/);
  writeFileSync(file, "");
  assert.equal(run(["runner"]).status, 1);
});

test("a unit test summary cannot replace a missing project or real LSP run", t => {
  const { run, compiler, lsp } = fixture(t);
  const unitOnly = 'import { test } from "node:test"; test("unit", () => {});';
  writeFileSync(join(compiler, "run.mjs"), unitOnly + 'console.log("ℹ main • rescript 12");');
  writeFileSync(join(lsp, "check.mjs"), unitOnly);
  const result = run();
  assert.equal(result.status, 1);
  assert.match(result.stderr, /missing results for monorepo/);
  assert.match(result.stderr, /missing results for Originals, Controls/);
});

test("a passing test cannot mask a second empty run or empty LSP results", t => {
  const { run, lsp } = fixture(t);
  const originals = 'Originals {"PASS":["01"],"PARTIAL":["04"],"N/A":["09"]}';
  const controls = 'Controls {"PASS":["02c"]}';
  function check(lines) {
    const output = ["ℹ tests 5", "ℹ pass 5", "ℹ skipped 0", ...lines].join("\n");
    writeFileSync(join(lsp, "check.mjs"), `console.log(${JSON.stringify(output)})`);
    return run(["lsp"]);
  }
  assert.equal(check([originals, controls]).status, 0);
  for (const lines of [
    ["ℹ tests 0", "ℹ pass 0", "ℹ skipped 0", originals, controls],
    ["# tests 0", originals, controls],
    ['Originals {"PASS":[]}', controls],
    [originals, 'Controls {"PASS":[]}'],
    [originals, 'Controls {"PASS":[""]}'],
    ['Originals {"PASS":["01"],"FAIL":["02"]}', controls],
    ["Originals {", controls],
  ]) {
    const result = check(lines);
    assert.equal(result.status, 1, lines.join("\n"));
    assert.match(result.stderr, /\[lsp\] Failed \(empty/);
  }
});

test("daily and manual runs select both jobs, but a broken PR comparison fails", () => {
  function select(event) {
    return spawnSync(process.execPath, [join(import.meta.dirname, "../.github/scripts/integration-paths.mjs")], {
      encoding: "utf8",
      env: { ...process.env, GITHUB_EVENT_NAME: event, BASE_SHA: "invalid-base", HEAD_SHA: "invalid-head" },
    });
  }
  for (const event of ["workflow_dispatch", "schedule"]) {
    const result = select(event);
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.stdout, "samples=true\ntemplates=true\n");
  }
  const pr = select("pull_request");
  assert.notEqual(pr.status, 0);
  assert.equal(pr.stdout, "");
});

test("PR paths select only relevant jobs and mixed changes take the union", () => {
  const workflow = ".github/workflows/integration-tests.yml";
  const yaml = readFileSync(join(import.meta.dirname, "..", workflow), "utf8");
  assert.ok(yaml.includes("run: node manual-test-projects/run-tests.mjs runner"));
  const samples = ["main/src/File.res", "monorepo/packages/ui/src/Hello.res",
    "automation/run.mjs", "lsp-code-actions/package.json", "run-tests.mjs"];
  const templates = ["src/main/kotlin/com/rescript/plugin/wizard/**", "src/main/resources/templates/**",
    "src/main/resources/META-INF/plugin.xml", "src/test/kotlin/com/rescript/plugin/wizard/**",
    "build.gradle.kts", "gradle.properties", ".github/scripts/**", "verification/**"];
  for (const pattern of [...templates, "manual-test-projects/**", workflow]) {
    assert.ok(yaml.includes(`- '${pattern}'`), `Missing PR trigger for ${pattern}`);
  }
  const unrelated = ["docs/file.md", "build.gradle.kts.bak", "unrelated\nmanual-test-projects/main/X.res"];
  assert.deepEqual(integrationJobs(unrelated), { samples: false, templates: false });
  for (const path of [workflow, ".github/scripts/integration-paths.mjs"]) {
    assert.deepEqual(integrationJobs([path]), { samples: true, templates: true });
  }
  for (const path of samples) {
    const sample = `manual-test-projects/${path}`;
    assert.deepEqual(integrationJobs([sample, ...unrelated]), { samples: true, templates: false });
    for (const pattern of templates) {
      const template = pattern.replace("**", "nested/file");
      assert.deepEqual(integrationJobs([template]), { samples: false, templates: true });
      assert.deepEqual(integrationJobs([template, sample]), { samples: true, templates: true });
    }
  }
});
