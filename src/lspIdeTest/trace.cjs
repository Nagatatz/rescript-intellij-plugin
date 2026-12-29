#!/usr/bin/env node
// Mirror the actual stdio session. Only record facts about the two fixture files.
const { spawn } = require("node:child_process");
const { appendFileSync } = require("node:fs");
const { join } = require("node:path");
const { pathToFileURL } = require("node:url");
const { StreamMessageReader } = require("vscode-jsonrpc/node");

const record = event => appendFileSync(join(__dirname, "../lsp.log"), event + "\n");
const uri = name => pathToFileURL(join(__dirname, "src", name + ".res")).href;
const main = uri("Main");
const requests = new Map();
record("started");
const server = spawn(process.execPath, [
  join(__dirname, "node_modules/@rescript/language-server/out/cli.js"),
  ...process.argv.slice(2)
], { stdio: ["pipe", "pipe", "inherit"] });
server.on("exit", code => process.exit(code ?? 1));

new StreamMessageReader(process.stdin).listen(({ id, method, params }) => {
  if (params?.textDocument?.uri === uri("Library")) {
    if (method === "textDocument/didOpen") record("library opened");
    if (method === "textDocument/codeAction") requests.set(id, "library actions");
    return;
  }
  if (params?.textDocument?.uri !== main) return;
  if (method === "textDocument/didOpen") record("opened");
  if (["textDocument/completion", "textDocument/definition", "textDocument/codeAction"].includes(method)) {
    record("request " + method);
  }
  if (method === "textDocument/didChange") {
    record("changed");
    if (params.contentChanges.at(-1).text.endsWith("Library.answerFrom\n")) record("prefix");
  }
  if (id !== undefined) requests.set(id, method);
});
new StreamMessageReader(server.stdout).listen(({ method, params, id, result }) => {
  if (method === "textDocument/publishDiagnostics" && params.uri === main) {
    for (const {severity, range} of params.diagnostics) {
      record(`diagnostic severity=${severity} line=${range.start.line} chars=${range.start.character}..${range.end.character}`);
    }
    if (params.diagnostics.some(d => d.severity === 1 && d.range.start.line === 0 &&
        d.range.start.character === 43 && d.range.end.character === 44 && d.message.includes(")"))) {
      record("syntax error");
    }
    if (params.diagnostics.length === 0) record("cleared");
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
