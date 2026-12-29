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
physical key bindings, other operating systems and the full
[code action inventory](https://github.com/Nagatatz/rescript-intellij-plugin/issues/92)
need separate coverage. The `uiTest` screenshot suite, unit coverage and
template integration tests have separate entry points.

## CI and troubleshooting

[ReScript LSP in IDEA](../.github/workflows/lsp-ide.yml) runs daily at 02:37 UTC.
For a pre-release check, select **Run workflow** and choose the candidate ref.
The job has read-only repository access and publishes no plugin.

Open `build/reports/lspIdeTest/steps.log` to see the ZIP digest, runtime versions
and last completed step. Compare `lsp.log` with that step. Missing or out-of-order
events fail the test. A startup failure can leave the LSP log absent.
On failure the workflow retains these logs and, when available, filtered
`idea.log` and `failure.log` for five days. Each file is limited to 8 KiB of
ASCII evidence. The temporary project, raw IDE output and server payloads
are excluded. To check the evidence validation on its own, run both commands.

```sh
node --test src/lspIdeTest/diagnostics.test.cjs
python3 -B src/lspIdeTest/test_run.py
```
