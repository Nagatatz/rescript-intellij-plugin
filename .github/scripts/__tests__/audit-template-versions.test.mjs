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
  const source = new URL(
    "../../../src/main/kotlin/com/rescript/plugin/wizard/templates/TemplateVersions.kt",
    import.meta.url,
  );
  const pins = Object.fromEntries(Array.from(
    readFileSync(source, "utf8").matchAll(/val (\w+) = "([^"]+)"/g),
    ([, name, value]) => [name, value],
  ));
  assert.ok(pins.REACT_NATIVE && pins.EXPO_REACT_NATIVE && pins.ASTRO_DOMUTILS);
  assert.deepEqual(reactNative, new Set([pins.REACT_NATIVE, pins.EXPO_REACT_NATIVE]));
  assert.equal(overrides.domutils, pins.ASTRO_DOMUTILS);
  assert.equal(dependencies.domutils, undefined);
  assert.ok(dependencies["@graphql-tools/graphql-file-loader"]);
});
