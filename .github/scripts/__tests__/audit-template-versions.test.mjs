import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

test("the audit includes distinct Expo and bare React Native trees and the Astro override", (t) => {
  const dir = mkdtempSync(join(tmpdir(), "wizard-audit-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const script = fileURLToPath(new URL("../audit-template-versions.mjs", import.meta.url));
  execFileSync(process.execPath, [script, dir]);
  const { dependencies, overrides } = JSON.parse(readFileSync(join(dir, "package.json"), "utf8"));
  const reactNative = new Set([dependencies["react-native"]]);
  for (const version of Object.values(dependencies)) {
    if (version.startsWith("npm:react-native@")) reactNative.add(version.slice("npm:react-native@".length));
  }
  assert.deepEqual(reactNative, new Set(["^0.85.3", "0.88.2"]));
  assert.equal(overrides.domutils, "4.1.2");
  assert.equal(dependencies.domutils, undefined);
  assert.ok(dependencies["@graphql-tools/graphql-file-loader"]);
});
