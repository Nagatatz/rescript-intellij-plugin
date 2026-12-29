import { spawn } from "node:child_process";
import { once } from "node:events";
import { resolve } from "node:path";
import { createInterface } from "node:readline";
import { stripVTControlCharacters } from "node:util";

const root = resolve(import.meta.dirname, "..");
const suites = new Map([
  ["compiler", [process.execPath, "manual-test-projects/automation/run.mjs"]],
  // A developer's npm config may otherwise treat a missing test script as success.
  ["lsp", ["npm", "--prefix", "manual-test-projects/lsp-code-actions", "--no-if-present", "test"]],
]);

const args = process.argv.slice(2);
if (args.length > 1 || (args.length === 1 && !suites.has(args[0]))) {
  console.error("Usage: node manual-test-projects/run-tests.mjs [compiler|lsp]");
  process.exit(2);
}

async function runSuite(name) {
  const [command, ...params] = suites.get(name);
  const child = spawn(command, params, { cwd: root, stdio: ["ignore", "pipe", "inherit"] });
  // Node's test runner can exit successfully with zero tests or skipped cases.
  // Stream the logs while checking its spec and TAP summaries.
  let passed = 0;
  let incomplete = 0;
  // The LSP npm command runs unit tests first. Their summary alone cannot
  // establish that the server ran. Also require both compiler projects.
  const missing = new Set(name === "compiler" ? ["main", "monorepo"] : ["Originals", "Controls"]);
  createInterface({ input: child.stdout }).on("line", line => {
    console.log(line);
    const text = stripVTControlCharacters(line);
    const evidence = name === "compiler"
      ? /^(?:ℹ|#) (main|monorepo) • rescript /.exec(text)
      : /^(Originals|Controls) \{"/.exec(text);
    if (evidence) missing.delete(evidence[1]);
    const count = /^(?:ℹ|#) (pass|skipped|todo|cancelled) (\d+)$/.exec(text);
    if (!count) return;
    if (count[1] === "pass") passed += Number(count[2]);
    else incomplete += Number(count[2]);
  });
  const [status, signal] = await once(child, "close");
  if (status !== 0) throw new Error(signal ?? `exit ${status}`);
  if (!passed || incomplete) throw new Error(`expected completed tests, got ${passed} passed, ${incomplete} incomplete`);
  if (missing.size) throw new Error(`missing results for ${[...missing].join(", ")}`);
}

// Keep both results visible when running locally, even if the first suite fails.
for (const name of args.length ? args : suites.keys()) {
  console.log(`[${name}] Running sample tests`);
  try {
    await runSuite(name);
    console.log(`[${name}] Passed regression checks`);
  } catch (error) {
    console.error(`[${name}] Failed (${error.message})`);
    process.exitCode = 1;
  }
}
