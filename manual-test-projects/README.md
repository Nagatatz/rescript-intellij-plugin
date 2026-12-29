# Manual Test Projects

Use these fixtures for automated compiler and language server checks or
open `main/` and `monorepo/` in a sandboxed IDE to exercise the plugin by hand.

## Automated regression tests

Run from the repository root on Linux with Node.js 24.20.0 and npm on
`PATH`. The first run needs registry access unless the npm cache is warm.
Both suites install their locked dependencies in temporary directories.
You can leave your IDE project and its dependencies in place. On a shared
host managed by `heavy`, prefix the commands below with `heavy`.

```bash
node manual-test-projects/run-tests.mjs           # compiler followed by LSP
node manual-test-projects/run-tests.mjs compiler  # main and monorepo
node manual-test-projects/run-tests.mjs lsp       # standalone language server
node manual-test-projects/run-tests.mjs runner    # runner and CI selection tests only
```

| Suite | What it checks | Direct command from the repository root |
|-------|----------------|-----------------------------------------|
| [Compiler](automation/README.md) | ReScript builds, expected diagnostics and generated JavaScript for `main` and the two-package workspace | `node manual-test-projects/automation/run.mjs` |
| [LSP](lsp-code-actions/README.md) | Code actions returned by the real language server for isolated samples | `npm --prefix manual-test-projects/lsp-code-actions test` |

The combined command runs the second suite even if the first fails.
Missing suites, failed commands, empty test runs and skipped tests give a
nonzero exit status. Keep Node's standard spec or TAP reporter enabled so
the runner can check the summary. To keep a local log, append
`> samples.log 2>&1` to the command. The CI selection job uses `runner`
to enforce the same checks on its own tests before scheduling the suites.

The runner also checks for compiler version lines for both projects and
the LSP suite's `Originals` and `Controls` results. Read the original
cases separately. Only `PASS` means the action worked. `PARTIAL` and
`N/A` record observed limitations that the pinned server must reproduce.
The [LSP results table](lsp-code-actions/README.md#expected-results-with-the-pinned-versions)
explains the expected diagnostics and rebuild results.

The [Integration Tests workflow](../.github/workflows/integration-tests.yml)
runs both sample jobs on PRs touching `manual-test-projects/**`, daily at
03:00 UTC and via **Actions → Integration Tests → Run workflow**.
Sample-only PRs leave the Gradle template job idle. Changes to the workflow
or its path selector, manual runs and the daily run exercise all jobs.
Each sample job uploads the checkout SHA and combined stdout and stderr as
`sample-compiler` or `sample-lsp` for 14 days, including on test failure.

These checks run without IntelliJ or the screenshot suite. Plugin loading,
popup contents, applying edits and undo in the IDE need separate
[interactive verification](https://github.com/Nagatatz/rescript-intellij-plugin/issues/107).

## Layout

```
manual-test-projects/
├── README.md             ← this file
├── run-tests.mjs         ← run both suites or select one
├── automation/           ← compiler tests and lockfiles
├── lsp-code-actions/     ← standalone language server tests
├── main/                 ← open this for most features
│   ├── package.json
│   ├── rescript.json
│   └── src/
│       ├── HoogleSearchSamples.res     ← Hoogle-style type signature search
│       ├── VariantSamples.res          ← variants + incomplete switch
│       ├── VariantUsage.res            ← cross-file variant references
│       ├── NarrowingSamples.res        ← type narrowing inlay hints (LSP)
│       ├── FlowSamples.res             ← Variant Flow Diagram
│       ├── ImpactSamples.res           ← Type Impact Preview
│       ├── UserDirectory.res(i)        ← public interface and private lookup
│       ├── CoverageSamples.res         ← Type Coverage Heat Map
│       ├── InteropSamples.res          ← JS Interop Risk Map
│       └── ExampleNotebook.resnb       ← ReScript Notebook
└── monorepo/             ← open this root for monorepo detection
    ├── pnpm-workspace.yaml
    ├── package.json
    └── packages/
        ├── shared/       ← Contact interface
        └── ui/           ← Hello and Banner, depends on shared
```

## Manual IDE setup

```bash
# Build the plugin once
./gradlew clean buildPlugin

# Install the test project's ReScript toolchain so LSP-driven features work
cd manual-test-projects/main
npm install
cd ../..

# Open one of the test projects in a sandboxed IDE
./gradlew runIde
# Then File → Open → manual-test-projects/main  (or monorepo)
```

`runIde` reuses the existing sandbox, so installed dependencies survive
restarts. Use `./gradlew clean runIde` only when you need a fresh
sandbox (e.g. after bumping `pluginVersion`).

## Feature → File → Steps

| Feature | File | What to do |
|---------|------|------------|
| **Hoogle Type Signature Search** | `main/src/HoogleSearchSamples.res` | `Shift+Shift` → switch to **ReScript Types** tab. Try queries: `string => int`, `(int, int) => int`, `array<'a> => option<'a>`, `=> option<'a>`, `option<'a> => 'a`. Confirm matches rank EXACT > TVAR_MATCH > PARTIAL. |
| **Add Missing Switch Arms** (intention) | `main/src/VariantSamples.res` | Place caret inside the body of `render`'s `switch` → `Alt+Enter` → "Add missing switch arms". `Loaded(_)` and `Failed(_)` should be inserted. |
| **Rename Variant Constructor** (intention) | `main/src/VariantSamples.res` + `VariantUsage.res` | Caret on `Loading` (in either file) → `Alt+Enter` → "Rename variant constructor". Confirm dialog shows 4 occurrences across 2 files; undo with one `Ctrl+Z`. `VariantUsage.res` is a *cross-file fixture* — it only re-uses constructors declared in `VariantSamples.res` so the rename can prove it touches multiple files. Open it on its own and nothing special happens; there is no dedicated tool window for it. |
| **Type Narrowing inlay** | `main/src/NarrowingSamples.res` | Needs LSP running (after `npm install`). Each `switch` arm should display an inlay hint indicating the narrowed type of the scrutinee. |
| **Variant Flow Diagram** | `main/src/FlowSamples.res` | Right tool window → **ReScript Switch Flow** → place caret inside the `switch` → diagram renders four branches. Toolbar: Copy Mermaid / Copy DOT. |
| **Type Impact Preview** | `main/src/ImpactSamples.res` | Right tool window → **ReScript Type Impact** → place caret on the `user` type declaration → references list populates (typeRef + constructor + field-access classifications). |
| **Type Coverage Heat Map** | `main/src/CoverageSamples.res` | Bottom tool window → **ReScript Type Coverage**. `CoverageSamples.res` should appear near the top of the "low coverage" sort because most `let`s are inferred. Color: red for < 30%. |
| **JS Interop Risk Map** | `main/src/InteropSamples.res` | Right tool window → **ReScript Interop Risk**. Should list `%raw`, `external`, `Obj.magic`, `@module`, `@bs.module` with HIGH/MEDIUM/LOW colour-coded risk. |
| **ReScript Notebook** | `main/src/ExampleNotebook.resnb` | Double-click in Project view to open. The cell-based editor should appear with a markdown cell + two code cells. Evaluate each cell; output is written back into the file. Toolbar → Export to Markdown. |
| **Monorepo `rescript.json` detection** | `monorepo/` | Open `monorepo/` as the project root → ReScript status bar widget reports the workspace package(s). Settings → ReScript → confirm `packageRoots` was auto-populated from `pnpm-workspace.yaml`. |

## Features not exercised by these fixtures

These produce fresh projects through the **New Project** wizard, so
there is nothing to commit — generate them on demand to test:

- Project Wizard new templates: **TanStack Start**, **Remix RR v7**,
  **Astro**, **Waku** (Validation combo should be hidden for all four)
- Project Wizard new **Database** axis (libSQL / Postgres / MySQL) on
  Hono, Hono GraphQL, Hono + Inertia, monorepo, full-stack
- **Hono + Inertia SSR** — generate the template, `npm install && npm
  run dev`, then `curl http://localhost:5173` should return prerendered
  HTML before hydration

## Regenerating compiled output

```bash
cd manual-test-projects/main
npx rescript build      # or `npm run build`
```

Compiled `.bs.js` / `lib/` artifacts are git-ignored.
