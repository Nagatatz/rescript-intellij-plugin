import assert from "node:assert/strict";
import { appendFileSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { pathToFileURL } from "node:url";

import { expectedAction, prepareCase, verifyBuild } from "./cases.mjs";
import { applyTextEdits } from "./edits.mjs";
import { samples, controls } from "./expectations.mjs";

const [, , phase, root] = process.argv;
const plan = join(root, "../actions.json");
const cases = [...samples, ...controls];
assert.deepEqual(cases.map(s => s.id), ["01", "02", "03", "04", "05", "06", "07", "08", "09", "02c", "04i"]);

if (phase === "prepare") {
  const records = cases.map(sample => {
    const { project, file, text } = prepareCase(root, sample);
    const uri = pathToFileURL(file).href;
    const expected = sample.unavailable ? sample.alternatives(uri) : expectedAction(sample, file);
    // IDEA rejects the bare path in 07. Require the exact server edit and both IDE warnings.
    const apply = !sample.unavailable && sample.id !== "07";
    const after = apply ? text.replace(...sample.after) : text;
    const intermediate = sample.edits?.length === 2 ? sample.edits.map(edit => applyTextEdits(text, [edit])) : [];
    const allowed = sample.id === "07" ? ["Add Documentation template"] :
      sample.unavailable && expected ? expected.map(action => action.title) : [];
    return { ...sample, path: relative(root, file), project, uri, expected, text, after, apply, intermediate, allowed };
  });
  writeFileSync(plan, JSON.stringify(records));
} else {
  assert.equal(phase, "verify");
  const steps = join(root, "../steps.log");
  const trace = readFileSync(join(root, "../lsp.log"), "utf8").split("\n");
  const records = JSON.parse(readFileSync(plan));
  assert.deepEqual(records.map(s => s.id), cases.map(s => s.id));
  const summary = { Originals: {}, Controls: {} };
  for (const sample of records) {
    const { id, unavailable } = sample;
    const project = join(root, id);
    const file = join(root, sample.path);
    assert.equal(readFileSync(file, "utf8"), sample.after);
    const events = trace.filter(line => line.startsWith(id + " ")).map(line => line.slice(id.length + 1));
    assert.ok(!events.some(e => e.startsWith("unexpected")), id + " unexpected LSP event");
    assert.ok(events.includes(unavailable ? "unavailable" : "offered"), id + " missing reply");
    if (!sample.apply) {
      assert.equal(sample.after, sample.text);
      assert.deepEqual(readdirSync(dirname(file)), [sample.file]);
    } else {
      assert.notEqual(sample.after, sample.text);
      const created = sample.create && join(dirname(file), sample.create.name);
      verifyBuild(sample, project, file, sample.after, created);
    }
    const outcome = id === "09" ? "N/A" : !sample.apply ? "NG" : id === "04" ? "PARTIAL" : "OK";
    const group = samples.some(original => original.id === id) ? summary.Originals : summary.Controls;
    (group[outcome] ??= []).push(id);
    const rebuild = !sample.apply ? "unchanged" : id === "04" ? "type error option<int>" :
      id === "03" ? "2 warnings 110" : "clean";
    appendFileSync(steps, id + " " + sample.name + " " + outcome + " " + rebuild + "\n");
  }
  for (const [label, group] of Object.entries(summary)) {
    appendFileSync(steps, label + " " + JSON.stringify(group) + "\n");
  }
}
