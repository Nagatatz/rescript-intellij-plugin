import { spawn } from "node:child_process";
import { once } from "node:events";
import { resolve } from "node:path";
import { createInterface } from "node:readline";
import { stripVTControlCharacters } from "node:util";

const root = resolve(import.meta.dirname, "..");
const suites = new Map([
  ["compiler", {
    argv: [process.execPath, "manual-test-projects/automation/run.mjs"],
    required: ["main", "monorepo"],
  }],
  // A developer's npm config may otherwise treat a missing test script as success.
  ["lsp", {
    argv: ["npm", "--prefix", "manual-test-projects/lsp-code-actions", "--no-if-present", "test"],
    required: ["Originals", "Controls"],
  }],
  // Run the test file directly so an empty file cannot count as a passing test.
  ["runner", { argv: [process.execPath, "manual-test-projects/run-tests.test.mjs"], required: [] }],
]);

const args = process.argv.slice(2);
if (args.length > 1 || (args.length === 1 && !suites.has(args[0]))) {
  console.error("Usage: node manual-test-projects/run-tests.mjs [compiler|lsp|runner]");
  process.exit(2);
}

// The LSP suite owns the exact case inventory. Only the originals can have
// known limitations, and each group must report actual successful cases.
function hasCases(group, payload) {
  let results;
  try {
    results = JSON.parse(payload);
  } catch {
    return false;
  }
  if (!Array.isArray(results?.PASS) || results.PASS.length === 0) return false;
  const outcomes = group === "Originals" ? ["PASS", "PARTIAL", "N/A"] : ["PASS"];
  return Object.entries(results).every(([outcome, ids]) =>
    outcomes.includes(outcome) && Array.isArray(ids) && ids.every(id => typeof id === "string" && id.trim()));
}

async function runSuite(name) {
  const { argv: [command, ...params], required } = suites.get(name);
  const child = spawn(command, params, { cwd: root, stdio: ["ignore", "pipe", "inherit"] });
  // Node's test runner can exit successfully with zero tests or skipped cases.
  // Stream the logs while checking its spec and TAP summaries.
  let passed = 0;
  let incomplete = 0;
  let invalid;
  // The LSP npm command runs unit tests first. Their summary alone cannot
  // establish that the server ran. Also require both compiler projects.
  const missing = new Set(required);
  createInterface({ input: child.stdout }).on("line", line => {
    console.log(line);
    const text = stripVTControlCharacters(line);
    const evidence = name === "compiler"
      ? /^(?:ℹ|#) (main|monorepo) • rescript /.exec(text)
      : /^(Originals|Controls) (.*)$/.exec(text);
    if (evidence) {
      const [, group, payload] = evidence;
      if (name === "lsp" && !hasCases(group, payload)) invalid = `empty or invalid ${group} results`;
      missing.delete(group);
    }
    const count = /^(?:ℹ|#) (tests|pass|fail|skipped|todo|cancelled) (\d+)$/.exec(text);
    if (!count) return;
    const value = Number(count[2]);
    if (count[1] === "tests" || count[1] === "pass") {
      if (value === 0) invalid = "empty test run";
      if (count[1] === "pass") passed += value;
    } else {
      incomplete += value;
    }
  });
  const [status, signal] = await once(child, "close");
  if (status !== 0) throw new Error(signal ?? `exit ${status}`);
  if (invalid) throw new Error(invalid);
  if (!passed || incomplete) throw new Error(`expected completed tests, got ${passed} passed, ${incomplete} incomplete`);
  if (missing.size) throw new Error(`missing results for ${[...missing].join(", ")}`);
}

// Keep both results visible when running locally, even if the first suite fails.
for (const name of args.length ? args : ["compiler", "lsp"]) {
  console.log(`[${name}] Running sample tests`);
  try {
    await runSuite(name);
    console.log(`[${name}] Passed regression checks`);
  } catch (error) {
    console.error(`[${name}] Failed (${error.message})`);
    process.exitCode = 1;
  }
}
