import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { copyFileSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { runCases } from "./cases.mjs";

// Keep both npm ci and compiler output away from a developer's open project.
const root = mkdtempSync(join(tmpdir(), "rescript-actions-"));
try {
  for (const file of ["package.json", "package-lock.json"]) {
    copyFileSync(file, join(root, file));
  }
  execFileSync(process.execPath, [
    process.env.npm_execpath, "ci", "--prefix", root, "--ignore-scripts",
    "--no-audit", "--no-fund", "--prefer-offline", "--include=dev", "--include=optional",
  ], { cwd: root, stdio: "inherit", timeout: 120_000 });

  const require = createRequire(join(root, "package.json"));
  const versions = { node: process.version, platform: process.platform, arch: process.arch };
  for (const name of ["rescript", "@rescript/language-server", "vscode-jsonrpc"]) {
    const manifest = join(root, "node_modules", name, "package.json");
    versions[name] = JSON.parse(readFileSync(manifest, "utf8")).version;
    assert.equal(versions[name], require("./package.json").devDependencies[name]);
  }
  console.log("Toolchain", JSON.stringify(versions));
  const late = spawnSync(process.execPath, ["test/late-error.mjs", root], {
    encoding: "utf8", timeout: 30_000,
  });
  assert.equal(late.status, 1, late.stderr);
  assert.match(late.stderr, /Error: (Server output after shutdown|Late error)/);
  console.log("Harness rejected a late server error (exit 1)");
  await runCases(root, require("vscode-jsonrpc/node"));
} finally {
  rmSync(root, { recursive: true, force: true });
}
