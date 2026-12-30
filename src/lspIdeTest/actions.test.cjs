const assert = require("node:assert/strict");
const test = require("node:test");
const observe = require("./actions.cjs");
const { verifyPopup } = observe;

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
  const unavailable = messages => run(sample, ...messages).includes("02 unavailable 1");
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
  for (const messages of cases) assert.ok(!run(sample, ...messages).includes("02 unavailable 1"));
});

test("reject a command, extra writes, ambiguous title or wrong edit", () => {
  const offered = result => run(positive, opened, diagnostics, status, request, { id: 42, result }).includes("02 offered 1");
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
  assert.deepEqual(run(wrapper, opened, first, change), ["02 opened", "02 intermediate", "02 edited"]);
  assert.deepEqual(run(wrapper, opened, first), ["02 opened", "02 intermediate"]);
  assert.equal(run(wrapper, opened, first, first).at(-1), "02 unexpected edit");
  assert.ok(!run(wrapper, opened, first, diagnostics, status, request, reply).some(e => e.includes("offered")));
});

test("an unexpected action or an RPC error cannot masquerade as a null result", () => {
  for (const response of [{ ...reply, result: [action] }, { ...reply, error: { code: -1 } }]) {
    assert.equal(run(sample, opened, diagnostics, status, request, response).at(-1), "02 unexpected response 1");
  }
});

const next = { ...request, id: 43 };
const cancel = { method: "$/cancelRequest", params: { id: 43 } };
const close = { method: "textDocument/didClose", params: { textDocument } };
const prefix = [opened, diagnostics, status, request];
const popup = (row, messages, ticket) => [
  ...run(row, ...messages), "02 popup " + ticket, ...(row.apply ? ["02 edited"] : []), "02 closed"
];

test("the first insertion of a wrapper must follow popup selection", () => {
  const wrapper = { ...positive, intermediate: ["one insert"] };
  const first = { ...change, params: { textDocument, contentChanges: [{ text: "one insert" }] } };
  const trace = run(wrapper, ...prefix, { id: 42, result: [action] }, first, change, close);
  const before = [...trace];
  before.splice(before.indexOf("02 edited"), 0, "02 popup 1");
  assert.throws(() => verifyPopup(wrapper, before), assert.AssertionError);
  const after = [...trace];
  after.splice(after.indexOf("02 intermediate"), 0, "02 popup 1");
  verifyPopup(wrapper, after);
  assert.throws(() => verifyPopup(positive, after), assert.AssertionError);
  after.splice(after.indexOf("02 intermediate"), 0, "02 intermediate");
  assert.throws(() => verifyPopup(wrapper, after), assert.AssertionError);
});

test("requests before readiness must finish but cannot establish a popup result", () => {
  const ready = [diagnostics, status];
  const later = [next, { id: 43, result: null }];
  const initial = [opened, request];
  for (const before of [[...initial, reply, ...ready], [...initial, ...ready, reply]]) {
    assert.throws(() => verifyPopup(sample, popup(sample, before, 1)), assert.AssertionError);
    const complete = popup(sample, [...before, ...later], 2);
    assert.ok(complete.includes("02 preliminary 1"));
    verifyPopup(sample, complete);
    assert.throws(() => verifyPopup(sample, complete.filter(line => line !== "02 request 1")), assert.AssertionError);
    assert.throws(() => verifyPopup(sample, complete.filter(line => line !== "02 ready")), assert.AssertionError);
  }
  verifyPopup(sample, popup(sample, [...initial, ...ready, ...later, reply], 2));
  verifyPopup(sample, popup(sample, [...initial, { ...cancel, params: { id: 42 } }, ...ready, ...later], 2));
  const failed = { id: 42, error: { code: -1 } };
  for (const prior of [ready, [failed, ...ready], [...ready, failed], [{ id: 42 }, ...ready]]) {
    const trace = popup(sample, [...initial, ...prior, ...later], 2);
    assert.ok(trace.includes("02 request 1"));
    assert.ok(trace.includes("02 unavailable 2"));
    for (const ticket of [1, 2]) {
      const replay = trace.map(line => line === "02 popup 2" ? "02 popup " + ticket : line);
      assert.throws(() => verifyPopup(sample, replay), assert.AssertionError);
    }
  }
});

test("a previous null result cannot hide a pending, failed or late request", () => {
  const first = [...prefix, reply];
  verifyPopup(sample, popup(sample, first, 1));
  for (const rest of [[next], [next, { id: 43, error: {} }], [next, { id: 43, result: [action] }]]) {
    assert.throws(() => verifyPopup(sample, popup(sample, [...first, ...rest], 1)), assert.AssertionError);
  }
  const complete = popup(sample, [...first, next, { id: 43, result: null }], 2);
  verifyPopup(sample, complete);
  assert.throws(() => verifyPopup(sample, [...complete, "02 request 3"]), assert.AssertionError);
  for (const line of complete) {
    assert.throws(() => verifyPopup(sample, complete.filter(x => x !== line)), assert.AssertionError);
  }
});

test("a case without diagnostics still requires a range and distinct outstanding request IDs", () => {
  const row = { ...sample, diagnostic: undefined };
  const clean = { ...status, params: { ...status.params, status: "success", errorCount: 0 } };
  verifyPopup(row, popup(row, [opened, clean, request, reply], 1));
  for (const messages of [
    [{ ...request, params: { textDocument } }, reply],
    [{ ...request, id: undefined }, { result: null }],
    [request, request, reply]
  ]) {
    assert.throws(() => verifyPopup(row, popup(row, [opened, clean, ...messages], 1)), assert.AssertionError);
  }
});

test("only an explicit cancellation clears its own request and cannot supply a result", () => {
  const cancelled = [...prefix, next, cancel];
  verifyPopup(sample, popup(sample, [...cancelled, reply], 1));
  assert.throws(() => verifyPopup(sample, popup(sample, cancelled, 2)), assert.AssertionError);
  const reversed = [...prefix, next, { id: 43, result: null }, reply];
  verifyPopup(sample, popup(sample, reversed, 1));
  assert.throws(() => verifyPopup(sample, popup(sample, reversed, 2)), assert.AssertionError);
});

test("a cancelled request reserves its ID until its reply has been discarded", () => {
  const cancelled = [...prefix, { ...cancel, params: { id: 42 } }];
  const reused = [...cancelled, request, reply];
  for (const messages of [reused, [...reused, reply]]) {
    const trace = popup(sample, messages, 2);
    assert.ok(trace.includes("02 unexpected request id"));
    assert.throws(() => verifyPopup(sample, trace), assert.AssertionError);
  }
  const fresh = [...cancelled, reply, request];
  assert.throws(() => verifyPopup(sample, popup(sample, fresh, 2)), assert.AssertionError);
  verifyPopup(sample, popup(sample, [...fresh, reply], 2));
  const unrelated = { ...request, method: "textDocument/hover" };
  for (const messages of [[...cancelled, unrelated, reply], [opened, diagnostics, status, unrelated, request, reply]]) {
    assert.ok(run(sample, ...messages).includes("02 unexpected request id"));
  }
});

test("a second bad edit or error invalidates even a matching popup and saved document", () => {
  // Also cover the extraction case where the LSP offers an edit but IDEA cannot apply it.
  for (const row of [positive, { ...positive, apply: false }]) {
    const first = [...prefix, { id: 42, result: [action] }];
    verifyPopup(row, popup(row, first, 1));
    for (const response of [{ error: {} }, { result: [{ ...action, edit: {} }] }, { result: null }]) {
      const bad = [...first, next, { id: 43, ...response }, { ...request, id: 44 }, { id: 44, result: [action] }];
      assert.throws(() => verifyPopup(row, popup(row, bad, 3)), assert.AssertionError);
    }
  }
});

test("a transient wrong edit after the correct document cannot be hidden by restoring it", () => {
  function trace(...changes) {
    const events = [];
    const observer = observe([positive], event => events.push(event));
    observer.request(opened);
    observer.response(diagnostics);
    observer.response(status);
    observer.request(request);
    observer.response({ id: 42, result: [action] });
    events.push("02 popup 1");
    for (const message of changes) observer.request(message);
    return events;
  }
  const wrong = { ...change, params: { textDocument, contentChanges: [{ text: "wrong" }] } };
  verifyPopup(positive, trace(change, close));
  assert.throws(() => verifyPopup(positive, trace(change)), assert.AssertionError);
  for (const extra of [[wrong, change], [change], [wrong]]) {
    const events = trace(change, ...extra, close);
    assert.ok(events.includes("02 unexpected edit"));
    assert.throws(() => verifyPopup(positive, events), assert.AssertionError);
  }
});
