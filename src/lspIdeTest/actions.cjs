// Observe one initial source snapshot per URI. Never log document contents or raw RPC data.
const { isDeepStrictEqual: same } = require("node:util");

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
  return {
    request({ id, method, params }) {
      const doc = params?.textDocument;
      const sample = files.get(doc?.uri);
      if (!sample) return;
      if (method === "textDocument/didOpen" && doc.text === sample.text) {
        open.set(sample, { version: doc.version, diagnostics: !sample.diagnostic });
        record(sample.id + " opened");
      }
      const snapshot = open.get(sample);
      if (!snapshot) return;
      if (method === "textDocument/didClose") open.delete(sample);
      if (method === "textDocument/didChange") {
        // IDEA can publish each insertion of a two-part wrapper separately.
        for (const change of params.contentChanges) {
          if (!change.range && !snapshot.started && sample.intermediate?.includes(change.text)) {
            snapshot.started = true;
            continue;
          }
          const edited = sample.apply && !change.range && change.text === sample.after;
          record(sample.id + (edited ? " edited" : " unexpected edit"));
          open.delete(sample);
        }
      }
      if (method === "textDocument/codeAction" && snapshot.ready && !snapshot.started &&
          (same(params.range, sample.at) || same(params.range, sample.diagnostic?.range))) {
        requests.set(id, { sample, snapshot });
      }
    },
    response({ method, params, id, result, error }) {
      if (method === "textDocument/publishDiagnostics") {
        const sample = files.get(params.uri);
        const snapshot = open.get(sample);
        if (!snapshot || snapshot.started ||
            (params.version !== undefined && params.version !== snapshot.version)) return;
        const expected = sample.diagnostic ? [{ source: "ReScript", tags: [], ...sample.diagnostic }] : [];
        snapshot.diagnostics = same(params.diagnostics, expected);
        if (!snapshot.diagnostics) snapshot.ready = false;
      }
      if (method === "rescript/compilationStatus") {
        const sample = projects.get(params.projectRootPath);
        const snapshot = open.get(sample);
        if (!snapshot || snapshot.started) return;
        const errors = Number(sample.diagnostic?.severity === 1);
        const warnings = Number(sample.diagnostic?.severity === 2);
        snapshot.ready = snapshot.diagnostics && params.errorCount === errors && params.warningCount === warnings &&
          params.status === (errors ? "error" : warnings ? "warning" : "success");
        if (snapshot.ready) record(sample.id + " ready");
      }
      if (method || !requests.has(id)) return;
      const { sample, snapshot } = requests.get(id);
      requests.delete(id);
      if (snapshot !== open.get(sample) || !snapshot.ready || snapshot.started) return;
      if (!error && matches(sample, result)) record(sample.id + (sample.unavailable ? " unavailable" : " offered"));
      else if (sample.unavailable) record(sample.id + " unexpected response");
    }
  };
};
