import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const configuration = {
  askToStartBuild: false,
  incrementalTypechecking: { enable: false },
  cache: { projectConfig: { enable: false } },
};

const capabilities = {
  workspace: {
    configuration: true,
    workspaceEdit: { documentChanges: true, resourceOperations: ["create"] },
  },
  textDocument: {
    codeAction: {
      codeActionLiteralSupport: {
        codeActionKind: { valueSet: ["quickfix", "refactor", "refactor.extract"] },
      },
    },
  },
};

// Use one server per file. This LSP can publish diagnostics without a document
// version, so an earlier build must never be able to satisfy the next case.
export async function query(rpc, project, file, text, sample, extra) {
  const rootUri = pathToFileURL(project).href;
  const uri = pathToFileURL(file).href;
  const cli = join(project, "node_modules/@rescript/language-server/out/cli.js");
  const child = spawn(process.execPath, [cli, "--stdio"], {
    cwd: project, stdio: ["pipe", "pipe", "inherit"],
  });
  const closed = new Promise((resolve, reject) => {
    child.once("error", reject);
    child.once("close", resolve);
  });
  const connection = rpc.createMessageConnection(
    new rpc.StreamMessageReader(child.stdout),
    new rpc.StreamMessageWriter(child.stdin),
  );
  const compiled = Promise.withResolvers();
  const failed = Promise.withResolvers();
  let diagnostics = [];
  connection.onRequest("client/registerCapability", () => null);
  connection.onRequest("workspace/configuration", ({ items }) => items.map(() => configuration));
  connection.onNotification("textDocument/publishDiagnostics", (message) => {
    if (message.uri === uri) diagnostics = message.diagnostics;
  });
  connection.onNotification("rescript/compilationStatus", (message) => {
    if (message.projectRootPath === project && message.status !== "compiling") compiled.resolve(message);
  });
  for (const notification of ["window/showMessage", "window/logMessage"]) {
    connection.onNotification(notification, ({ type, message }) => {
      if (type === 1 || type === 2) failed.reject(new Error(message));
    });
  }
  connection.onError(([error]) => failed.reject(error));
  connection.listen();

  async function requestActions() {
    const result = await connection.sendRequest("initialize", {
      processId: process.pid, rootUri, rootPath: project, capabilities,
      workspaceFolders: [{ uri: rootUri, name: "sample" }],
      initializationOptions: { extensionConfiguration: configuration },
    });
    assert.equal(result.capabilities.codeActionProvider, true);
    console.log("initialize OK, codeActionProvider enabled");
    await connection.sendNotification("initialized", {});
    await connection.sendNotification("textDocument/didOpen", {
      textDocument: { uri, languageId: "rescript", text, version: 1 },
    });
    // The pinned server reads .compiler.log on didOpen and publishes this
    // status after the diagnostics. A clean file can get no diagnostics at all.
    const status = await compiled.promise;
    const observed = diagnostics;
    const context = { diagnostics: [...observed, ...extra] };
    const request = (range) => connection.sendRequest("textDocument/codeAction", {
      textDocument: { uri }, range, context,
    });
    const actions = await request(sample.at);
    const reply = { status, range: sample.at, diagnostics: observed, extra, actions };
    // For unavailable fixes, also test a selection covering the diagnostic.
    if (sample.unavailable && context.diagnostics.length) {
      const range = context.diagnostics[0].range;
      reply.selection = { range, actions: await request(range) };
    }
    console.log("codeAction", JSON.stringify(reply).replaceAll(project, "<project>"));
    if (reply.selection) assert.equal(reply.selection.actions, null);
    await connection.sendNotification("textDocument/didClose", { textDocument: { uri } });
    await connection.sendRequest("shutdown");
    // The RPC reader dispatches on a later tick. After shutdown, observe
    // stdout directly too, so a final error immediately followed by EOF
    // cannot be lost when the child closes before the notification runs.
    child.stdout.once("data", () => failed.reject(new Error("Server output after shutdown")));
    await connection.sendNotification("exit");
    return reply;
  }

  const timer = setTimeout(() => {
    failed.reject(new Error("Language server timed out after 20 seconds"));
    child.kill("SIGKILL");
  }, 20_000);
  try {
    const reply = await Promise.race([
      requestActions(), failed.promise,
      closed.then((code) => { throw new Error(`Server exited before reply (code ${code})`); }),
    ]);
    const code = await Promise.race([closed, failed.promise]);
    assert.equal(code, 0, "Language server did not exit cleanly");
    return reply;
  } finally {
    clearTimeout(timer);
    connection.dispose();
    if (child.exitCode === null && !child.signalCode) child.kill("SIGKILL");
    await closed;
  }
}
