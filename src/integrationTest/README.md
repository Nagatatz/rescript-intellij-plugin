# Native editor regressions on a ReScript workspace

Run from the repository root with JDK 25, Node.js 20.11+ and npm on `PATH`.
The suite uses the existing `integrationIdeTest` sandbox. It needs the Gradle
dependencies for IntelliJ IDEA and the npm packages in the
[workspace lockfile](testData/editor-workspace/package-lock.json). The first run
can require network access. The CLI tests use `npm ci --prefer-offline` with
install scripts disabled in JUnit temporary directories. Leave the checked-in
sample free of installed dependencies and generated files.

```sh
heavy ./gradlew integrationIdeTest --tests '*RescriptSampleProjectIntegrationTest' \
  --rerun --max-workers=1 --no-parallel
```

On hosts without the shared build wrapper, omit `heavy`. Keep `--rerun` when
changing the sample so Gradle executes the test task again even if the compiled
test class is unchanged. To include the other IDE-backed regressions, drop the
`--tests` filter. The wizard package has its own `integrationTest` task.

## What to inspect

The [20 cases](kotlin/com/rescript/plugin/samples/RescriptSampleProjectIntegrationTest.kt)
use fresh copies of [editor-workspace](testData/editor-workspace). Both packages
define `Price.res` and `Price.resi` with different APIs.

| Operation | Expected observation |
| --- | --- |
| Extract module to file | Only `core/src/Order.res` changes and `core/src/Fee.res` appears. Undo restores the original files. A sibling collision, nested declaration or alias prevents extraction. |
| Publish or hide a declaration | The matching interface changes. A consumer can use a newly published variant. Hiding `double` breaks `Order.res` until undo. |
| Switch file | The selected file belongs to the same package. A missing local counterpart leaves the current file selected. |
| Complete a variant | The lookup reflects edits in `Shipping.res`. Selecting `Courier` inserts a payload hole and places the caret there. An opening record brace suppresses variant suggestions. |
| Edit module references | Committed PSI tracks nested `include` and `open` changes and undo. Comments and strings contribute no references. |
| Type and repair JSX | Paired names, automatic closing, self-closing tags, warning text, severity, range shifts and undo match the editor state. |
| Change workspace files | npm and pnpm globs select the expected package roots and server candidates as configs appear and disappear. Generated dependencies are excluded. |

Each compiler observation builds a fresh copy of the current `core` documents
with ReScript 12.2.0. Successful builds must print `42` through Node.js.
Expected compiler failures must identify the affected consumer and hidden symbol.
The `ui` package supplies JSX and PSI inputs only. The headless IntelliJ fixture
loads the source directories and ReScript configs. Workspace discovery and
npm use the manifests in the temporary disk copy. The fixture disables the
ReScript LSP startup provider for each case so a language server discovered
elsewhere cannot supply completion or diagnostics. Fixture teardown restores
the provider. Interactive IDE, live LSP and Marketplace screenshot checks run
separately.

## Evidence

Check the current run's
`build/test-results/integrationIdeTest/TEST-com.rescript.plugin.samples.RescriptSampleProjectIntegrationTest.xml`
for 20 cases with zero failures, errors and skips. Open
`build/reports/tests/integrationIdeTest/index.html` for per-case details.
Missing tools, installation errors and unexpected compiler results fail the
affected tests. A missing or stale report cannot establish a pass.
