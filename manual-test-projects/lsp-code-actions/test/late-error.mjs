// Negative harness test only. Run in a separate process so the parent can
// assert a nonzero exit even though this deliberately faulty server exits 0.
import { mkdirSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join } from "node:path";
import { query } from "./lsp.mjs";

const root = process.argv[2];
const project = join(root, "shutdown-test");
const bin = join(project, "node_modules/@rescript/language-server/out");
mkdirSync(bin, { recursive: true });
writeFileSync(join(bin, "cli.js"), `
  const rpc = require("vscode-jsonrpc/node");
  const connection = rpc.createMessageConnection(process.stdin, process.stdout);
  connection.onRequest("initialize", () => ({ capabilities: { codeActionProvider: true } }));
  connection.onNotification("textDocument/didOpen", () =>
    connection.sendNotification("rescript/compilationStatus", {
      projectRootPath: process.cwd(), status: "success", errorCount: 0, warningCount: 0,
    }));
  connection.onRequest("textDocument/codeAction", () => []);
  connection.onRequest("shutdown", () => null);
  connection.onNotification("exit", async () => {
    await connection.sendNotification("window/logMessage", { type: 1, message: "Late error" });
    process.exit(0);
  });
  connection.listen();
`);

const rpc = createRequire(join(root, "package.json"))("vscode-jsonrpc/node");
const start = { line: 0, character: 0 };
await query(rpc, project, join(project, "Demo.res"), "", { at: { start, end: start } }, []);
