import { execFileSync } from "node:child_process";

// Keep these inputs aligned with pull_request.paths in integration-tests.yml.
const shared = [".github/workflows/integration-tests.yml", ".github/scripts/integration-paths.mjs"];
const templateInputs = [
  "src/main/kotlin/com/rescript/plugin/wizard/",
  "src/main/resources/templates/",
  "src/main/resources/META-INF/plugin.xml",
  "src/test/kotlin/com/rescript/plugin/wizard/",
  "build.gradle.kts",
  "gradle.properties",
  ".github/scripts/",
  "verification/",
];

export function integrationJobs(paths) {
  const all = paths.some(path => shared.includes(path));
  return {
    samples: all || paths.some(path => path.startsWith("manual-test-projects/")),
    templates: all || paths.some(path => templateInputs.some(input =>
      input.endsWith("/") ? path.startsWith(input) : path === input)),
  };
}

if (import.meta.main) {
  const { GITHUB_EVENT_NAME, BASE_SHA, HEAD_SHA } = process.env;
  let jobs = { samples: true, templates: true };
  if (GITHUB_EVENT_NAME === "pull_request") {
    if (![BASE_SHA, HEAD_SHA].every(sha => /^[0-9a-f]{40}$/.test(sha))) {
      throw new Error("The PR comparison requires both commit SHAs");
    }
    // Check both sides of renames and keep embedded newlines inside filenames.
    const files = execFileSync("git", [
      "diff", "--name-only", "-z", "--no-renames", `${BASE_SHA}...${HEAD_SHA}`, "--",
    ], { encoding: "utf8" });
    jobs = integrationJobs(files.split("\0"));
  }
  console.log(`samples=${jobs.samples}`);
  console.log(`templates=${jobs.templates}`);
}
