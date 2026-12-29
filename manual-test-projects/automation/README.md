# Compiler regression tests for the manual projects

Run this command from the repository root with Node.js 24 or 26 and npm on
Linux. On a shared development host, prefix the command with `heavy`.

```sh
node manual-test-projects/automation/run.mjs
```

The first run needs access to the npm registry or a populated npm cache.
No installation in the checkout is needed. The runner uses Node's built-in
test framework and checks the installed ReScript CLI version against 12.2.0
in each project. It runs serially and limits the compiler to one Rayon
thread. Allow two minutes per subprocess for cold installs and builds.

## CI and logs

Use the same entry point after setting up Node and npm. Capture stdout and
stderr together and keep the command's exit status. This example uses Bash.

```bash
set -o pipefail
log=$(mktemp "${RUNNER_TEMP:-/tmp}/rescript-compiler.XXXXXX")
node manual-test-projects/automation/run.mjs 2>&1 | tee "$log"
```

Keep the log with the checkout SHA. It includes the platform, Node and
compiler versions, case names, expected diagnostics and the test summary.
A successful run must finish with both projects passing and zero failures,
cancellations or skips. Missing tools, an unexpected diagnostic, a timeout
or missing generated JavaScript fail the run. A negative case must fail
compilation for the specified reason and compile again after the edit.

## What the tests cover

- **main** runs the generated ES modules for coverage samples, direction
  and traffic switches, options and results, narrowing, recursive expressions,
  JS interop and a directory of users from `ImpactSamples`.
- **Intentional diagnostic** keeps the original `VariantSamples.render`
  incomplete. The default build warns (8) and both missing arms throw at
  runtime. A separate copy promotes warning 8 to an error. After both arms
  are added, values from `VariantUsage` exercise the repaired function.
- **Interfaces** reject a call to a hidden helper and a mismatched result
  type in separate projects. Each repair is checked through the generated JS.
- **monorepo** uses real npm workspace links and builds from `packages/ui`.
  `Banner` uses the original `Hello` and the namespaced `Shared.Contact`.
  Editing the dependency must change the greeting on an incremental build.
  The abstract type test starts in a separate workspace and checks that
  `Banner.bs.js` is absent before repairing the caller. Each greeting runs
  in a fresh Node process to reload transitive imports.

These checks cover compilation and runtime behaviour. IDE workspace discovery,
LSP interactions, notebook execution, screenshots and pnpm installation are
outside this suite. The main manifest pins the language server for manual
use. This command does not start it.

## Isolation and lockfiles

Each run creates unique temporary directories under the OS temp directory,
copies only named inputs, runs `npm ci --ignore-scripts` there and removes
the directories on normal completion or test failure. Local `node_modules`,
build output, local lockfiles and IDE settings are never copied. The test
uses npm's regular package cache. To check a populated cache without network
access, set `npm_config_offline=true` for this command.

Manual installs can generate ignored `package-lock.json` files. The test
keeps its own npm lockfiles in `locks/main.json` and `locks/monorepo.json`
and copies each to its temporary project's `package-lock.json`. When
updating a pin, regenerate the corresponding lock with
`npm install --package-lock-only --ignore-scripts` in a fresh copy of that
project containing its package manifests and the previous lock. Review the
resolved packages and integrity hashes, copy the lock back to `locks/`,
update the expected CLI version in `run.mjs` if needed and rerun the suite.
