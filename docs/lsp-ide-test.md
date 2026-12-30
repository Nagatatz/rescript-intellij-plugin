# Run the ReScript plugin in IntelliJ IDEA

Use Linux x86-64 with JDK 25, Python 3.10 or newer, Node.js 24 with npm,
Xvfb, xauth and the usual IDEA desktop libraries. Run from the checkout root.

```sh
./gradlew lspIdeTest --max-workers=1 --no-parallel
```

On a shared machine with the `heavy` launcher, prefix the command with `heavy`.
The first run needs network access to populate the Gradle and npm caches.
The task starts its own Xvfb display. No existing IDE, project, desktop session,
Robot server, Marketplace token or screenshot setup is required.

## What the run verifies

1. Gradle builds the distribution ZIP and a separate test driver JAR using the
   existing platform SDK. The controller unpacks the ZIP into an empty plugins
   directory. The driver depends on the installed `com.rescript.plugin`.
2. The controller copies [the fixture](../src/lspIdeTest/fixture) into a temporary
   directory, runs `npm ci`, checks ReScript 12.2.0 and the language server
   1.72.0, then compiles and imports the generated JavaScript to check the value 42.
3. The SDK's full IDEA and bundled JBR open that copy with isolated user home,
   configuration, system, plugins and logs. The test activity opens `Main.res`
   and waits for a visible editor, indexing and the language server.
4. The driver appends an unmatched `)` in the open editor. It checks for a
   nonempty error on that character and verifies that both the editor and the
   language server clear the diagnostic when the driver removes it.
5. Basic Completion must display `answerFromLibrary` in the lookup. Accepting
   it must restore the complete expected document. Go to Declaration must move
   the active editor to `src/Library.res`, line 1, column 5.
6. The Alt+Enter action opens the intentions popup on the declaration.
   The driver selects **Add type annotation** from the platform LSP provider,
   checks the entire edited document and saves it. The first line must change
   from `let answerFromLibrary = 42` to `let answerFromLibrary: int = 42`.
7. A transparent stdio proxy records selected events from the fixture's actual
   language server. The run requires ordered diagnostics, completion, definition
   and code action evidence alongside the IDE assertions. Both saved source
   files must match the expected text. The project must rebuild and return 42.

The proxy rejects diagnostics whose version differs from the latest document
change. It matches each full Main.res change against the expected text and
accepts a clear only while the restored document is current. This checks
event order and the visible editor state. A versionless response cannot
prove which version the server analyzed.

The driver runs inside IDEA and uses editor commands and the platform action
system. This covers a Linux virtual display and the version selected by
`platformVersion`. The diagnostic is a syntax error. Incremental type checking,
physical key bindings and other operating systems need separate coverage. The `uiTest` screenshot suite, unit coverage and
template integration tests have separate entry points.

## Code actions

Run the nine [original samples](../manual-test-projects/lsp-code-actions)
and two positive controls in a separate sandbox with the same prerequisites.

```sh
./gradlew lspIdeCodeActions --max-workers=1 --no-parallel
```

Each case has its own ReScript project, source directory and compiler log.
The projects share one temporary npm install and open in one IDEA workspace.
The driver opens each file at the position used by the standalone test and
invokes Show Intention Actions (Alt+Enter). Only a visible item from the
platform LSP provider with the expected title can be selected. The driver
waits for IDEA to collect the expected action before opening a positive case.
It ignores lists that were already open and checks the editor held by each
visible intention step. The companion reads the private `myEditor` field on
build 262 and fails if the SDK no longer exposes it in that form.
It checks the original text and a single unselected caret at the planned
offset before invocation, on both sides of synchronous collection, and
immediately before selecting or dismissing an item.
It waits for the action to finish and checks the displayed rows against the
intention list on successive event dispatch turns. Before reporting an absent
item it also calls IDEA's synchronous intention collector for the same editor.
On build 262 this waits for lazy quick fixes under the caret. The completed LSP
items must agree with the visible list and the expected unrelated actions.
This uses an internal platform API in the test companion. Recheck its behavior
when updating the IDE. The controller checks the files saved by IDEA and
runs the real compiler again after an edit.

Read `build/reports/lspIdeCodeActions/steps.log` for the popup, provider,
saved result and separate summaries for originals and controls. Compare it
with `lsp.log` for the corresponding server events. The proxy matches the
open document, project compilation status, diagnostic when expected, request
range and ID, and the expected workspace edit or specific negative response.
The trace assigns each matching request a local number from `didOpen` onward.
Each needs a reply or an explicit client cancellation. A request sent before
the project is ready still has to finish, but its reply is marked `preliminary`
and cannot establish a result. A cancelled ID stays reserved until its late
reply has been discarded. The popup marker identifies the last validated reply
to a request sent after readiness. The controller
rechecks the full sequence after IDEA exits to catch missing or conflicting
replies even when an earlier request succeeded. Each sample must close with
`didClose`. A further change after the expected edit fails the check even
if the final saved contents are restored.
A two-insertion edit can also emit an `intermediate` snapshot. The trace
allows one known partial insertion between the popup selection and the
final edit. An insertion before selection fails the check.

The task succeeds when it reproduces the [pinned observations](lsp-fallback-matrix.md#5-code-actions-with-a-connected-language-server).
For 02 and 06 the standalone test reports N/A because it has no edit to
apply. Here they count as NG because the expected action is absent in the
IDE even though the input problem is present. The DCE check runs separately
and the driver does not inject its result into IDEA. For 07 the test requires
the exact two file operations and original edit in the LSP reply, a popup
with only the unrelated LSP documentation action, both path warnings in
`idea.log`, and no source or file-list changes. The driver dismisses negative
cases without choosing a substitute. A changed outcome, missing evidence
or timeout fails the task. Review a changed result before updating a baseline.

Run the evidence tests without starting the IDE with these commands.

```sh
node --test src/lspIdeTest/*.test.cjs
python3 -B src/lspIdeTest/test_run.py
```

## CI and troubleshooting

[ReScript LSP in IDEA](../.github/workflows/lsp-ide.yml) runs daily at 02:37 UTC.
For a pre-release check, select **Run workflow** and choose the candidate ref.
The job runs the evidence tests and the smoke test. It does not run the code
action cases. It has read-only repository access and publishes no plugin.

Open `build/reports/lspIdeTest/steps.log` to see the ZIP digest, runtime versions
and last completed step. Compare `lsp.log` with that step. Missing or out-of-order
events fail the test. A startup failure can leave the LSP log absent.
On failure the workflow retains these logs and, when available, filtered
`idea.log` and `failure.log` for five days. Each file is limited to 8 KiB of
ASCII evidence. The temporary project, raw IDE output and server payloads
are excluded.
