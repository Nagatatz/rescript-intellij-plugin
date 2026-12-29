import assert from "node:assert/strict";
import test from "node:test";
import { pathToFileURL } from "node:url";
import { checkUnavailable } from "./cases.mjs";
import { samples } from "./expectations.mjs";
import { applyTextEdits, checkedAction, range } from "./edits.mjs";

test("apply unsorted LSP edits to original UTF-16 positions", () => {
  const source = "let x = 1\n// 🌍!\n";
  const edits = [
    { range: range(0, 8, 0, 9), newText: "Some(1)" },
    { range: range(1, 5, 2, 0), newText: ".\n" },
  ];
  assert.equal(applyTextEdits(source, edits), "let x = Some(1)\n// 🌍.\n");
});

test("all ordered pairs of edits on four characters match simultaneous replacement", () => {
  // Finite model: LF-free ASCII source, one insertion/replacement per span.
  // Empty spans are allowed, including two inserts at the same offset.
  const text = "abcd";
  const edit = (start, end, newText) => ({ range: range(0, start, 0, end), newText });
  for (let a = 0; a <= text.length; a++) {
    for (let b = a; b <= text.length; b++) {
      for (let c = b; c <= text.length; c++) {
        for (let d = c; d <= text.length; d++) {
          const edits = [edit(a, b, "X"), edit(c, d, "YZ")];
          const expected = text.slice(0, a) + "X" + text.slice(b, c) + "YZ" + text.slice(d);
          assert.equal(applyTextEdits(text, edits), expected, JSON.stringify(edits));
        }
      }
    }
  }
});

test("reject invalid and overlapping edits", () => {
  for (const span of [range(-1, 0), range(0, -1), range(0, 4), range(1, 0),
    range(0, 1.5), range(0, 2, 0, 1)]) {
    assert.throws(() => applyTextEdits("abc", [{ range: span, newText: "" }]), assert.AssertionError);
  }
  assert.throws(() => applyTextEdits("abc", [
    { range: range(0, 1, 0, 3), newText: "" },
    { range: range(0, 0, 0, 2), newText: "" },
  ]), /Overlapping/);
});

test("LSP ranges match direct string replacement (seed 217)", () => {
  let seed = 217;
  const pick = (size) => {
    seed = (Math.imul(1664525, seed) + 1013904223) >>> 0;
    return seed % size;
  };
  const alphabet = ["a", "\n", "😀", "β", " ", "あ", "(", ")", "_"];
  const sample = () => Array.from({ length: pick(24) }, () => alphabet[pick(alphabet.length)]).join("");
  const position = (prefix) => ({
    line: prefix.match(/\n/g)?.length ?? 0,
    character: prefix.length - prefix.lastIndexOf("\n") - 1,
  });
  for (let i = 0; i < 200; i++) {
    const prefix = sample(), removed = sample(), suffix = sample(), newText = sample();
    const source = prefix + removed + suffix;
    const edit = { range: { start: position(prefix), end: position(prefix + removed) }, newText };
    assert.equal(applyTextEdits(source, [edit]), prefix + newText + suffix,
      JSON.stringify({ seed: 217, i, source, edit }));
  }
});

test("reject missing or ambiguous actions, extra writes and unexpected commands", () => {
  const edits = [{ range: range(0, 0), newText: "Some(" }];
  const expected = { title: "Wrap", kind: "quickfix", edit: { changes: { "file:///Demo.res": edits } } };
  const extra = { ...expected.edit.changes, "file:///Other.res": edits };
  for (const actions of [
    null, [], [expected, expected], [{ ...expected, command: { command: "run" } }],
    [{ ...expected, edit: { changes: extra } }],
    [{ ...expected, edit: { ...expected.edit, documentChanges: [{ kind: "delete" }] } }],
  ]) {
    assert.throws(() => checkedAction(actions, expected), assert.AssertionError);
  }
});

test("06 rejects a deletion or command disguised as an unrelated action", () => {
  const sample = samples.find(({ id }) => id === "06");
  const file = "06_remove_unused.res";
  const actions = sample.alternatives(pathToFileURL(file).href);
  checkUnavailable(sample, file, actions);
  const modified = structuredClone(actions);
  modified[0].edit.documentChanges[0].edits = [{ range: range(4, 0, 4, 41), newText: "" }];
  assert.throws(() => checkUnavailable(sample, file, modified), assert.AssertionError);
  modified[0].kind = "quickfix";
  assert.throws(() => checkUnavailable(sample, file, modified), assert.AssertionError);
  actions[1].command = { command: "delete" };
  assert.throws(() => checkUnavailable(sample, file, actions), assert.AssertionError);
});
