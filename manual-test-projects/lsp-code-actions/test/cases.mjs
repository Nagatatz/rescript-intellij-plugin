import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, readFileSync, readdirSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { pathToFileURL } from "node:url";

import { query } from "./lsp.mjs";
import { controls, samples } from "./expectations.mjs";
import { applyTextEdits, checkedAction, range } from "./edits.mjs";

const read = (file) => readFileSync(file, "utf8");

function prepare(root, sample) {
  const project = join(root, sample.id);
  const dir = "src/" + sample.id.slice(0, 2);
  const file = join(project, dir, sample.file);
  const source = read(join(dir, sample.file));
  const text = sample.prepare ? sample.prepare(source) : source;
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, text);
  const config = JSON.parse(read("rescript.json"));
  config.sources = [{ dir }];
  writeFileSync(join(project, "rescript.json"), JSON.stringify(config));
  copyFileSync("package.json", join(project, "package.json"));
  symlinkSync(join(root, "node_modules"), join(project, "node_modules"), "junction");
  return { project, file, text };
}

function tool(project, script, args, expectedExit) {
  const cli = join(project, "node_modules/rescript/cli", script + ".js");
  const result = spawnSync(process.execPath, [cli, ...args], {
    cwd: project, encoding: "utf8", timeout: 30_000,
    env: { ...process.env, RAYON_NUM_THREADS: "1", NO_COLOR: "1" },
  });
  if (result.error) throw result.error;
  const output = (result.stdout + result.stderr).replaceAll(project, "<project>");
  console.log(script, ...args, "exit", result.status, output.trim());
  assert.equal(result.status, expectedExit);
  return result.stdout;
}

function compile(project, expectedExit) {
  const output = tool(project, "rescript", ["build"], expectedExit);
  const log = read(join(project, "lib/bs/.compiler.log"));
  assert.match(log, /^#Start\(\d+\)\n[\s\S]*#Done\(\d+\)\s*$/);
  return { log, output };
}

function reanalyze(project, file) {
  const reports = JSON.parse(tool(project, "rescript-tools", ["reanalyze", "-json"], 0));
  assert.deepEqual(reports, [{
    name: "Warning Dead Value", kind: "warning", file, range: [4, 0, 4, 41],
    message: "unusedFunction is never used",
  }]);
  return { source: "reanalyze", message: reports[0].message, severity: 2, range: range(...reports[0].range) };
}

function checkDiagnostics(sample, status, diagnostics) {
  const errorCount = Number(sample.diagnostic?.severity === 1);
  const warningCount = Number(sample.diagnostic?.severity === 2);
  assert.equal(status.status, errorCount ? "error" : warningCount ? "warning" : "success");
  assert.equal(status.errorCount, errorCount);
  assert.equal(status.warningCount, warningCount);
  const expected = sample.diagnostic ? [{ source: "ReScript", tags: [], ...sample.diagnostic }] : [];
  assert.deepEqual(diagnostics, expected);
}

export function expectedAction(sample, file) {
  const uri = pathToFileURL(file).href;
  const document = (uri, edits) => ({ textDocument: { uri, version: null }, edits });
  const created = sample.create && join(dirname(file), sample.create.name);
  const isFix = !!sample.diagnostic;
  const expected = isFix ? { changes: { [uri]: sample.edits } } : {
    documentChanges: created ? [
      { kind: "create", uri: pathToFileURL(created).href, options: { overwrite: false, ignoreIfExists: true } },
      document(pathToFileURL(created).href, [{ range: range(0, 0), newText: sample.create.text }]),
      // Only case 07 emits a raw absolute path for the already open file.
      document(file, sample.edits),
    ] : [document(uri, sample.edits)],
  };
  return { title: sample.title, kind: isFix ? "quickfix" : "refactor.rewrite", edit: expected };
}

function applyAction(sample, file, text, actions, diagnostics) {
  const action = checkedAction(actions, expectedAction(sample, file));
  const created = sample.create && join(dirname(file), sample.create.name);
  if (sample.diagnostic) assert.deepEqual(action.diagnostics, diagnostics);
  const edits = sample.diagnostic ? action.edit.changes[pathToFileURL(file).href] : action.edit.documentChanges.at(-1).edits;
  const actual = applyTextEdits(text, edits);
  const after = text.replace(...sample.after);
  assert.notEqual(after, text);
  assert.equal(actual, after);
  if (created) {
    const contents = applyTextEdits("", action.edit.documentChanges[1].edits);
    assert.equal(contents, sample.create.text);
    writeFileSync(created, contents, { flag: "wx" });
  }
  writeFileSync(file, actual);
  return { after, created };
}

export function verifyBuild(sample, project, file, after, created) {
  const { log, output } = compile(project, sample.id === "04" ? 1 : 0);
  if (sample.id === "04") {
    assert.equal(log.match(/We've found a bug for you!/g)?.length, 1);
    assert.ok(log.includes(file + ":6:15-34"));
    assert.match(log, /This has type: option<int>\s+But this function argument is expecting: int/);
  } else if (sample.id === "03") {
    assert.equal(log.match(/Warning number 110\b/g)?.length, 2);
    assert.equal(log.match(/Warning number/g)?.length, 2);
  } else {
    assert.match(log, /^#Start\(\d+\)\s+#Done\(\d+\)\s*$/);
  }
  assert.equal(read(file), after);
  if (created) {
    assert.equal(read(created), sample.create.text);
    assert.match(output, /Compiled 2 modules/);
  }
  const files = created ? [sample.file, sample.create.name] : [sample.file];
  assert.deepEqual(readdirSync(dirname(file)).sort(), files.sort());
  console.log("After", JSON.stringify({ source: after, created: sample.create }));
}

export function checkUnavailable(sample, file, actions) {
  // Even a known refactor title could carry a deletion or command.
  assert.deepEqual(actions, sample.alternatives(pathToFileURL(file).href));
}

export function prepareCase(root, sample) {
  const { project, file, text } = prepare(root, sample);
  compile(project, sample.diagnostic?.severity === 1 ? 1 : 0);
  const extra = sample.id === "06" ? [reanalyze(project, file)] : [];
  return { project, file, text, extra };
}

async function runCase(root, rpc, sample) {
  const { project, file, text, extra } = prepareCase(root, sample);
  const { diagnostics, actions, status } = await query(rpc, project, file, text, sample, extra);
  checkDiagnostics(sample, status, diagnostics);
  assert.equal(read(file), text, "Server changed the source before applying the edit");
  assert.deepEqual(readdirSync(dirname(file)), [sample.file]);
  if (sample.unavailable) {
    checkUnavailable(sample, file, actions);
    return "N/A";
  }
  const { after, created } = applyAction(sample, file, text, actions, diagnostics);
  verifyBuild(sample, project, file, after, created);
  return sample.partial ? "PARTIAL" : "PASS";
}

export async function runCases(root, rpc) {
  assert.deepEqual(samples.map((sample) => sample.id),
    ["01", "02", "03", "04", "05", "06", "07", "08", "09"]);
  const failed = [];
  for (const [label, cases] of [["Originals", samples], ["Controls", controls]]) {
    const results = {};
    for (const sample of cases) {
      console.log("\n---", sample.id, sample.name);
      let outcome = "FAIL";
      try {
        outcome = await runCase(root, rpc, sample);
      } catch (error) {
        console.error(error.stack.replaceAll(root, "<run>"));
        failed.push(sample.id);
      }
      (results[outcome] ??= []).push(sample.id);
      console.log(outcome, sample.id, sample.name, sample.unavailable ?? sample.partial ?? "");
    }
    console.log(label, JSON.stringify(results));
  }
  assert.deepEqual(failed, [], "Unexpected results");
}
