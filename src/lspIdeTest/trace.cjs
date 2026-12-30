#!/usr/bin/env node
// Mirror the actual stdio session. Only record facts about the test fixtures.
const { spawn } = require("node:child_process");
const { appendFileSync, readFileSync, existsSync } = require("node:fs");
const { join } = require("node:path");
const { pathToFileURL } = require("node:url");
const diagnosticEvent = require("./diagnostics.cjs");
const { StreamMessageReader } = require("vscode-jsonrpc/node");

const record = event => appendFileSync(join(__dirname, "../lsp.log"), event + "\n");
const uri = name => pathToFileURL(join(__dirname, "src", name + ".res")).href;
const main = uri("Main");
const plan = join(__dirname, "../actions.json");
const actions = existsSync(plan) && require("./actions.cjs")(JSON.parse(readFileSync(plan)), record);
// 1.72.0 uses full document sync and can omit versions on publishDiagnostics.
// Track the exact source snapshot without keeping document text in the report.
const original = actions ? "" : readFileSync(join(__dirname, "src/Main.res"), "utf8");
const end = original.trimEnd().length;
const edits = new Map([
  [original.trimEnd() + ")\n", "broken"],
  [original, "restored"],
  [original.replace("answerFromLibrary", "answerFrom"), "prefix"]
]);
let snapshot;
let version;
const requests = new Map();
record("started");
const server = spawn(process.execPath, [
  join(__dirname, "node_modules/@rescript/language-server/out/cli.js"),
  ...process.argv.slice(2)
], { stdio: ["pipe", "pipe", "inherit"] });
server.on("exit", code => process.exit(code ?? 1));

new StreamMessageReader(process.stdin).listen(({ id, method, params }) => {
  if (actions) return actions.request({ id, method, params });
  if (params?.textDocument?.uri === uri("Library")) {
    if (method === "textDocument/didOpen") record("library opened");
    if (method === "textDocument/codeAction") requests.set(id, "library actions");
    return;
  }
  if (params?.textDocument?.uri !== main) return;
  if (method === "textDocument/didOpen" && params.textDocument.text === original) record("opened");
  if (["textDocument/completion", "textDocument/definition", "textDocument/codeAction"].includes(method)) {
    record("request " + method);
  }
  if (method === "textDocument/didChange") {
    version = params.textDocument.version;
    const change = params.contentChanges.at(-1);
    snapshot = change && !change.range ? edits.get(change.text) : undefined;
    record(snapshot ?? "unexpected edit");
  }
  if (id !== undefined) requests.set(id, method);
});
new StreamMessageReader(server.stdout).listen(({ method, params, id, result, error }) => {
  if (actions) return actions.response({ method, params, id, result, error });
  if (method === "textDocument/publishDiagnostics" && params.uri === main) {
    for (const {severity, range} of params.diagnostics) {
      record(`diagnostic severity=${severity} line=${range.start.line} chars=${range.start.character}..${range.end.character}`);
    }
    const event = diagnosticEvent(snapshot, version, params, end);
    if (event) record(event);
  }
  if (method || !requests.has(id)) return;
  const request = requests.get(id);
  requests.delete(id);
  if (request === "library actions") {
    record("library actions " + (result?.length ?? 0));
    if (result?.some(item => item.title === "Add type annotation" && item.edit)) record("annotation");
  }
  if (request === "textDocument/completion") {
    const items = result?.items ?? result ?? [];
    if (items.some(item => item.label === "answerFromLibrary")) record("completion");
  }
  if (request === "textDocument/definition") {
    const locations = Array.isArray(result) ? result : [result];
    if (locations.some(loc => (loc?.uri ?? loc?.targetUri) === uri("Library"))) record("definition");
  }
});
process.stdin.pipe(server.stdin);
server.stdout.pipe(process.stdout);
