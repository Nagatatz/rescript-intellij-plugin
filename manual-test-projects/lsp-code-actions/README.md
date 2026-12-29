# ReScript LSP code actions

Run from the repository root with Node.js 24 and npm.

```sh
npm --prefix manual-test-projects/lsp-code-actions test
```

This exercises the **standalone language server**. IDE discovery, popup display,
selection, application and undo in IntelliJ are still unverified. Track those
checks in [#92](https://github.com/Nagatatz/rescript-intellij-plugin/issues/92)
and [#107](https://github.com/Nagatatz/rescript-intellij-plugin/issues/107).
No IDE, plugin, screenshot test or running build watcher is required.

The nine files in `src/01` through `src/09` come unchanged from
[PR #96 at 4b2c593c14eb73c6d2dea1e94af98dce7705022b](https://github.com/Nagatatz/rescript-intellij-plugin/tree/4b2c593c14eb73c6d2dea1e94af98dce7705022b/manual-test-projects/lsp-code-actions/src).
That PR restored the original samples from the parent of `8bfdb4ef`. Several
samples contain intentional errors. Running a build over all nine together
would mask later diagnostics.

## What the command verifies

Use Linux with a writable, executable temporary directory and access to the
npm registry or a populated npm cache. The command also runs the edit tests
(including 200 generated replacements with seed 217 and 70 pairs of edits). It runs `npm ci`
with the committed lockfile, scripts disabled and platform packages enabled
in a temporary directory. It shares that install across isolated projects
and removes the directory at the end. An existing checkout's dependencies,
sources and build products are left alone.

A separate harness test uses a deliberately faulty stdio peer that logs an
error after receiving `exit` and then exits normally. The client must fail
with a nonzero exit. This check does not contribute to the action counts.

Each sample case compiles one file with ReScript 12.2.0, then launches a fresh
`@rescript/language-server` 1.72.0 over stdio. The client checks
`initialize`, opens the exact source and waits for the project's terminal
`rescript/compilationStatus`. This server reads `lib/bs/.compiler.log` on
open and can publish diagnostics without a document version. Fresh projects
and a single open document per server prevent reuse of earlier diagnostics.
The client checks the status, counts, diagnostic message, severity, source
and range before accepting the response to `textDocument/codeAction`.

The test compares the complete target edit, including destinations, before
applying the returned text at UTF-16 offsets. It compares the resulting
source with the expected full text, checks the file list and recompiles.
It does not execute generated placeholders.

## Expected results with the pinned versions

| # | Target | Result | Evidence checked |
|---|---|---|---|
| 01 | `simpleAddMissingCases` | PASS | Warning 8 at the switch. Adds South, East and West with `failwith("TODO")`. Clean rebuild. |
| 02 | `wrapInSome` | N/A | The argument diagnostic says `But this function argument is expecting: option<int>`. The value wrapper looks for `Somewhere wanted:`. The response at `42` is `null`. |
| 03 | `addUndefinedRecordFields` | PASS | Adds `age` and `email` with `%todo`. Rebuild exits 0 with two warnings 110. Both values still need implementations. |
| 04 | `simpleConversion` | PARTIAL | The two insertions produce `toInt(Int.fromString("42"))`. Rebuild exits 1 with a new `option<int>` versus `int` error at the converted expression. |
| 05 | `didYouMean` | PASS | Replaces just the misspelled reference with `myValue`. Clean rebuild. |
| 06 | `removeUnusedCode` | N/A | `rescript-tools reanalyze -json` reports the dead declaration. Passing that diagnostic to the LSP yields only type annotation and documentation actions. Both complete responses are checked, including their edits. |
| 07 | `extractLocalModuleToFile` | PARTIAL | Creates `Inner.res`, moves the exact body and recompiles both modules. The server sends a file URI for the new file and a bare path for the original. The harness accepts only the exact expected source path. IDE compatibility is unknown. |
| 08 | `expandCatchAllPatterns` | PASS | Replaces only `_` with `Green \| Blue`. Clean rebuild. |
| 09 | `applyUncurried` | N/A | ReScript 12 builds `f(42)` without a diagnostic requiring a dot. The response at the call is `null`. |

Separate positive controls change only temporary copies. **02c** wraps a
pattern in `Some(42)`. **04i** converts a float with `Float.toInt`. Both
must rebuild cleanly and appear under `Controls`, outside the nine originals.

## Reading the log

Capture both streams in CI. For example, append `>lsp-actions.log 2>&1` to
the command. The log includes tool versions, compiler exit codes, per-case
diagnostics and action payloads, edited sources and separate summaries.
The client rejects any further server output after shutdown.
An exit code of zero means the pinned expectations were reproduced, including
the precise failure in 04. Only `PASS` counts as a successful original action.
Every `N/A` and `PARTIAL` requires the observed evidence above. Unexpected
responses, missing tools, timeouts and changed rebuild outcomes fail the
command. If an upstream fix changes the results, review the evidence and
update the expectations deliberately.
