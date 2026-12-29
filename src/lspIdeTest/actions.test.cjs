const assert = require("node:assert/strict");
const test = require("node:test");
const observe = require("./actions.cjs");

const position = { line: 5, character: 12 };
const at = { start: position, end: position };
const diagnostic = { message: "Expected option<int>", severity: 1, range: {
  start: position, end: { line: 5, character: 14 }
} };
const sample = {
  id: "02", project: "/02", uri: "file:///02/A.res", text: "original", at, diagnostic,
  unavailable: true, expected: null,
};
const action = { title: "Wrap", kind: "quickfix", edit: { changes: { [sample.uri]: [] } } };
const positive = { ...sample, unavailable: false, apply: true, expected: action, title: action.title, after: "edited" };
const textDocument = { uri: sample.uri, version: 3, text: sample.text };
const opened = { method: "textDocument/didOpen", params: { textDocument } };
const diagnostics = { method: "textDocument/publishDiagnostics", params: {
  uri: sample.uri, version: 3, diagnostics: [{ source: "ReScript", tags: [], ...diagnostic }]
} };
const status = { method: "rescript/compilationStatus", params: {
  projectRootPath: "/02", status: "error", errorCount: 1, warningCount: 0
} };
const request = { id: 42, method: "textDocument/codeAction", params: { textDocument, range: at } };
const reply = { id: 42, result: null };
const change = { method: "textDocument/didChange", params: { textDocument, contentChanges: [{ text: "edited" }] } };

function run(row, ...messages) {
  const events = [];
  const observer = observe([row], event => events.push(event));
  for (const message of messages) {
    if (!message.method || message.method === diagnostics.method || message.method === status.method) observer.response(message);
    else observer.request(message);
  }
  return events;
}

test("only an ordered, complete exchange can establish an unavailable action", () => {
  const exchange = [opened, diagnostics, status, request, reply];
  const unavailable = messages => run(sample, ...messages).includes("02 unavailable");
  assert.ok(unavailable(exchange));
  for (const event of exchange) assert.ok(!unavailable(exchange.filter(x => x !== event)));
  function checkPermutations(order, remaining) {
    if (!remaining.length) assert.equal(unavailable(order), order.every((x, i) => x === exchange[i]));
    for (const event of remaining) checkPermutations([...order, event], remaining.filter(x => x !== event));
  }
  checkPermutations([], exchange);
});

test("a changed source, stale diagnostics, wrong range, unrelated reply or RPC error is not N/A", () => {
  const cases = [
    [{ ...opened, params: { textDocument: { ...textDocument, text: "other" } } }, diagnostics, status, request, reply],
    [opened, { ...diagnostics, params: { ...diagnostics.params, version: 2 } }, status, request, reply],
    [opened, diagnostics, status, { ...request, params: { textDocument, range: {} } }, reply],
    [opened, diagnostics, { ...status, params: { ...status.params, projectRootPath: "/02c" } }, request, reply],
    [opened, diagnostics, status, { ...request, params: { textDocument: { ...textDocument, uri: "file:///02c/A.res" }, range: at } }, reply],
    [opened, diagnostics, status, request, { id: 41, result: null }],
    [opened, diagnostics, status, request, { id: 42, error: {} }],
    [opened, diagnostics, status, request, change, reply],
  ];
  for (const messages of cases) assert.ok(!run(sample, ...messages).includes("02 unavailable"));
});

test("reject a command, extra writes, ambiguous title or wrong edit", () => {
  const offered = result => run(positive, opened, diagnostics, status, request, { id: 42, result }).includes("02 offered");
  assert.ok(offered([action]));
  assert.ok(!offered([action, action]));
  assert.ok(!offered([{ ...action, command: {} }]));
  assert.ok(!offered([{ ...action, edit: { ...action.edit, documentChanges: [] } }]));
  assert.ok(!offered([{ ...action, disabled: {} }]));
  assert.ok(!offered([{ ...action, title: "Other" }]));
  assert.equal(run(positive, opened, change).at(-1), "02 edited");
  assert.equal(run({ ...positive, after: "wrong" }, opened, change).at(-1), "02 unexpected edit");
  assert.equal(run(sample, opened, change).at(-1), "02 unexpected edit");
});

test("only the known intermediate snapshot can precede a two-part edit", () => {
  const wrapper = { ...positive, intermediate: ["one insert"] };
  const first = { ...change, params: { textDocument, contentChanges: [{ text: "one insert" }] } };
  assert.deepEqual(run(wrapper, opened, first, change), ["02 opened", "02 edited"]);
  assert.deepEqual(run(wrapper, opened, first), ["02 opened"]);
  assert.equal(run(wrapper, opened, first, first).at(-1), "02 unexpected edit");
  assert.equal(run(wrapper, opened, first, diagnostics, status, request, reply).includes("02 offered"), false);
});

test("an unexpected action or an RPC error cannot masquerade as a null result", () => {
  for (const response of [{ ...reply, result: [action] }, { ...reply, error: { code: -1 } }]) {
    assert.equal(run(sample, opened, diagnostics, status, request, response).at(-1), "02 unexpected response");
  }
});
