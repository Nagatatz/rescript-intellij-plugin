const assert = require("node:assert/strict");
const test = require("node:test");
const diagnosticEvent = require("./diagnostics.cjs");

const error = {
  severity: 1,
  range: { start: { line: 0, character: 43 }, end: { line: 0, character: 44 } },
  message: "Unexpected )"
};

test("a stale publication cannot count as an error or a recovery", () => {
  assert.equal(diagnosticEvent("broken", 2, { version: 1, diagnostics: [error] }, 43), undefined);
  assert.equal(diagnosticEvent("restored", 3, { version: 1, diagnostics: [] }, 43), undefined);
});

test("matching and versionless publications still require the expected snapshot", () => {
  for (const params of [{ version: 3 }, {}]) {
    const errors = { ...params, diagnostics: [error] };
    const empty = { ...params, diagnostics: [] };
    assert.equal(diagnosticEvent("broken", 3, errors, 43), "syntax error");
    assert.equal(diagnosticEvent("broken", 3, empty, 43), undefined);
    assert.equal(diagnosticEvent("restored", 3, empty, 43), "cleared");
    assert.equal(diagnosticEvent("restored", 3, errors, 43), undefined);
    assert.equal(diagnosticEvent("prefix", 3, empty, 43), undefined);
  }
});
