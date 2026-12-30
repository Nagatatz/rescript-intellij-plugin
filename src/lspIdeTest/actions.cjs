// Observe one initial source snapshot per URI. Never log document contents or raw RPC data.
const { isDeepStrictEqual: same } = require("node:util");
const assert = require("node:assert/strict");

function matches(sample, result) {
  if (sample.unavailable) return same(result, sample.expected);
  if (!Array.isArray(result)) return false;
  const matches = result.filter(action => action.title === sample.title);
  if (matches.length !== 1) return false;
  const [action] = matches;
  return action.kind === sample.expected.kind && same(action.edit, sample.expected.edit) &&
    action.command === undefined && action.disabled === undefined;
}

module.exports = function observe(cases, record) {
  const files = new Map(cases.map(sample => [sample.uri, sample]));
  const projects = new Map(cases.map(sample => [sample.project, sample]));
  const open = new Map();
  const requests = new Map();
  // Substitute local sequence numbers for potentially sensitive JSON-RPC IDs in the trace.
  let sequence = 0;
  return {
    request({ id, method, params }) {
      if (method === "$/cancelRequest") {
        const pending = requests.get(params.id);
        if (pending) {
          requests.delete(params.id);
          record(pending.sample.id + " cancelled " + pending.ticket);
        }
        return;
      }
      const doc = params?.textDocument;
      const sample = files.get(doc?.uri);
      if (!sample) return;
      if (method === "textDocument/didOpen" && doc.text === sample.text) {
        open.set(sample, { version: doc.version, diagnostics: !sample.diagnostic });
        record(sample.id + " opened");
      }
      const snapshot = open.get(sample);
      if (!snapshot) return;
      if (method === "textDocument/didClose") {
        open.delete(sample);
        record(sample.id + " closed");
        return;
      }
      if (method === "textDocument/didChange") {
        // IDEA can publish each insertion of a two-part wrapper separately.
        for (const change of params.contentChanges) {
          if (snapshot.edited) {
            record(sample.id + " unexpected edit");
            continue;
          }
          if (!change.range && !snapshot.started && sample.intermediate?.includes(change.text)) {
            snapshot.started = true;
            continue;
          }
          const edited = sample.apply && !change.range && change.text === sample.after;
          record(sample.id + (edited ? " edited" : " unexpected edit"));
          snapshot.edited = true;
        }
      }
      if (method === "textDocument/codeAction" && snapshot.ready && !snapshot.started && !snapshot.edited &&
          (same(params.range, sample.at) || (sample.diagnostic && same(params.range, sample.diagnostic.range)))) {
        if (!(typeof id === "string" || Number.isInteger(id)) || requests.has(id)) {
          record(sample.id + " unexpected request id");
          return;
        }
        const ticket = ++sequence;
        record(sample.id + " request " + ticket);
        requests.set(id, { sample, snapshot, ticket });
      }
    },
    response({ method, params, id, result, error }) {
      if (method === "textDocument/publishDiagnostics") {
        const sample = files.get(params.uri);
        const snapshot = open.get(sample);
        if (!snapshot || snapshot.started || snapshot.edited ||
            (params.version !== undefined && params.version !== snapshot.version)) return;
        const expected = sample.diagnostic ? [{ source: "ReScript", tags: [], ...sample.diagnostic }] : [];
        snapshot.diagnostics = same(params.diagnostics, expected);
        if (!snapshot.diagnostics && snapshot.ready) {
          record(sample.id + " unexpected diagnostics");
          snapshot.ready = false;
        }
      }
      if (method === "rescript/compilationStatus") {
        const sample = projects.get(params.projectRootPath);
        const snapshot = open.get(sample);
        if (!snapshot || snapshot.started || snapshot.edited) return;
        const errors = Number(sample.diagnostic?.severity === 1);
        const warnings = Number(sample.diagnostic?.severity === 2);
        const ready = snapshot.diagnostics && params.errorCount === errors && params.warningCount === warnings &&
          params.status === (errors ? "error" : warnings ? "warning" : "success");
        if (ready && !snapshot.ready) record(sample.id + " ready");
        if (!ready && snapshot.ready) record(sample.id + " unexpected status");
        snapshot.ready = ready;
      }
      if (method || !requests.has(id)) return;
      const { sample, snapshot, ticket } = requests.get(id);
      requests.delete(id);
      const valid = snapshot === open.get(sample) && snapshot.ready && !snapshot.started && !snapshot.edited &&
        !error && matches(sample, result);
      const outcome = !valid ? "unexpected response" : sample.unavailable ? "unavailable" : "offered";
      record(sample.id + " " + outcome + " " + ticket);
    }
  };
};

// Check the complete trace after IDEA exits, including events racing with popup selection.
module.exports.verifyPopup = function verifyPopup(sample, trace) {
  const { id, apply, unavailable } = sample;
  const events = trace.filter(line => line.startsWith(id + " ")).map(line => line.slice(id.length + 1));
  assert.deepEqual(events.slice(0, 2), ["opened", "ready"], id + " missing ready document");
  assert.equal(events.pop(), "closed", id + " missing didClose");
  if (apply) assert.equal(events.pop(), "edited", id + " missing final edit");
  const popup = events.pop();
  const pending = new Set();
  let latest;
  for (const event of events.slice(2)) {
    const match = /^(request|cancelled|offered|unavailable) (\d+)$/.exec(event);
    assert.ok(match, id + " unexpected event: " + event);
    const [, kind, ticket] = match;
    if (kind === "request") {
      assert.ok(!pending.has(ticket));
      pending.add(ticket);
    } else {
      assert.ok(pending.delete(ticket), id + " unmatched response " + ticket);
      if (kind === "cancelled") continue;
      assert.equal(kind, unavailable ? "unavailable" : "offered");
      latest = ticket;
    }
  }
  assert.equal(pending.size, 0, id + " unresolved request");
  assert.ok(latest, id + " missing response");
  assert.equal(popup, "popup " + latest, id + " stale popup evidence");
};
