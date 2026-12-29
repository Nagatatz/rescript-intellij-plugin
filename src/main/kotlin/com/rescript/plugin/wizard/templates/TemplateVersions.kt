package com.rescript.plugin.wizard.templates

/**
 * Centralized version constants for dependencies and tooling referenced by project templates.
 *
 * Having a single source of truth simplifies coordinated version bumps, makes upgrades
 * reviewable in a single diff, and prevents drift between templates that share a dependency.
 * When bumping a constant here, re-run the template integration tests to ensure the new
 * version still installs and builds.
 */
object TemplateVersions {
    // ReScript core
    val RESCRIPT = "^12.3.1"
    val RESCRIPT_CORE = "^1.6.1"
    val RESCRIPT_REACT = "^0.15.0"

    // Compiled `.res.mjs` output imports `@rescript/runtime/lib/es6/...` (e.g.
    // `Stdlib_JsExn.js`) at runtime. The package is a transitive dependency
    // of the `rescript` compiler, but pnpm's strict layout hides transitive
    // deps from user code — so every template declares it as a direct
    // dependency to keep the runtime accessible to vitest / node / browsers.
    val RESCRIPT_RUNTIME = "^12.3.1"

    // Build tools
    // Raw Vite pin used when templates need a direct `vite` dep (fallback away
    // from Vite+). Vite+ bundles its own vite under the hood.
    val VITE = "^8.4.6"

    // Use the exact vite alias and Vitest version published in vite-plus's dependencies.
    // CLI and core use different release numbers. Keep the coverage provider in sync, too.
    // Update .github/scripts/fixtures/vite-plus-upstream.json and re-run the wizard tests together.
    val VITE_PLUS = "1.12.0"
    val VITE_PLUS_CORE = "8.4.5000"
    val VITE_PLUS_VITE_ALIAS = "npm:@voidzero-dev/vite-plus-core@$VITE_PLUS_CORE"
    val VITE_PLUS_VITEST = "5.1.2"
    val VITE_PLUS_VITEST_COVERAGE_V8 = "5.1.2"
    val VITEJS_PLUGIN_REACT = "^6.4.0"
    val VITEST = "5.1.2"

    // React
    val REACT = "^19.3.1"
    val REACT_DOM = "^19.3.1"
    val REACT_TYPES = "^19.3.4"
    val REACT_DOM_TYPES = "^19.3.0"

    // Backend
    val HONO = "^5.0.6"
    val HONO_AWS_LAMBDA = "^1.0.4"
    val HONO_NODE_SERVER = "^2.2.0"
    val NODE_TYPES = "^26.6.12"

    // Hono + Inertia (server-driven SPA bridge). The 0.x range is alpha; bump together with INERTIA_REACT.
    val HONO_INERTIA = "^0.8.1"
    val INERTIA_REACT = "^3.12.0"

    // Next.js
    val NEXTJS = "^16.5.3"

    // Electron
    val ELECTRON = "^45.8.2"
    val ELECTRON_BUILDER = "^26.18.0"

    // Expo's bundledNativeModules.json specifies the supported React Native version.
    // The bare Community CLI template can track newer React Native releases.
    val EXPO_REACT_NATIVE = "0.88.2"
    val EXPO = "~58.1.5"
    val REACT_NATIVE = "^0.89.1"

    // React Native Community CLI (bare workflow)
    val RN_COMMUNITY_CLI = "^21.1.2"
    val RN_METRO_CONFIG = "^0.89.1"
    val RN_BABEL_PRESET = "^0.89.1"
    val RN_TYPESCRIPT_CONFIG = "^0.89.1"

    // Cloudflare Workers
    val WRANGLER = "^4.177.0"
    val CF_WORKERS_TYPES = "^5.20261223.1"

    // AWS Lambda
    val AWS_LAMBDA_TYPES = "^8.10.166"

    // Floor is 0.28.1, not 0.28.0: GHSA-g7r4-m6w7-qqqr (dev-server arbitrary file
    // read on Windows) covers >=0.27.3 <0.28.1, and a caret range still lets a
    // lockfile resolve to the vulnerable 0.28.0.
    val ESBUILD = "^0.28.2"

    // Monorepo tooling
    val CONCURRENTLY = "^10.1.0"

    // TypeScript (used as devDependency where interop is needed)
    val TYPESCRIPT = "^7.1.2"

    // Package manager versions published via Corepack (`packageManager` field in package.json)
    val PNPM = "12.31.0"
    val NPM = "12.2.3"
    val YARN = "4.19.0"

    // Bun runtime + package manager. v1.2+ introduces the text-based `bun.lock`
    // lockfile and the pnpm-style `bun --filter` monorepo selector; the template
    // generators assume both. Floor pinned to the latest stable so corepack
    // resolves a recent runtime when scaffolding new projects.
    val BUN = "1.5.0"

    // Database (libsql client + Drizzle ORM)
    val LIBSQL_CLIENT = "^0.18.0"
    val DRIZZLE_ORM = "^0.45.4"
    val DRIZZLE_KIT = "^0.31.11"

    // PostgreSQL: postgres-js (lighter than node-postgres, drizzle-recommended).
    // Bumped together with DRIZZLE_ORM since the dialect adapter ships in drizzle-orm.
    val POSTGRES_JS = "^4.4.0"

    // MySQL: mysql2 driver (drizzle-recommended).
    val MYSQL2 = "^3.27.0"

    // Container image tags used by templates' compose.yaml for local Postgres / MySQL.
    // Pinned to the current LTS image major; bump intentionally.
    val POSTGRES_DOCKER_IMAGE = "postgres:18-alpine"
    val MYSQL_DOCKER_IMAGE = "mysql:8.4"

    // Validation
    val ZOD = "^4.6.7"

    // Sury 11 declares ReScript 12 as its peer and labels the parse target (~to).
    val SURY = "^11.1.0"

    // OpenAPI / Hono ecosystem
    // @hono/zod-openapi v1 requires zod v4; they must be bumped together.
    val HONO_ZOD_OPENAPI = "^1.7.0"
    val SCALAR_HONO_API_REFERENCE = "^0.12.34"

    // GraphQL (Hono GraphQL template)
    val GRAPHQL = "^17.1.0"
    val GRAPHQL_YOGA = "^6.2.1"

    // rescript-relay (FULL_STACK GraphQL variant client). 4.x targets ReScript 12
    // and bundles Relay compiler 20.1.1 internally; relay-compiler must match.
    val RESCRIPT_RELAY = "^4.6.2"
    val RELAY_COMPILER = "^20.1.1"

    // res-x (Bun + Vite + HTMX framework) and its Bun peer dependency
    val RESCRIPT_X = "^1.4.1"
    val RESCRIPT_BUN = "^2.1.0"

    // HTMX CDN version used by the res-x template's Layout.res
    val HTMX_CDN = "2.0.11"

    // AWS Lambda runtime types (separate from @types/aws-lambda)
    val AWS_LAMBDA = "^1.0.7"

    // Node.js engine range used by templates
    val NODE_ENGINE = ">=24"

    // Node.js major version used by `.nvmrc` / `.node-version` (pairs with NODE_ENGINE)
    val NODE_MAJOR = "24"

    // Vitest coverage provider used by `test:coverage` scripts
    val VITEST_COVERAGE_V8 = "5.1.2"

    // TanStack Start (full-stack React, Vite-based) and its router peer
    val TANSTACK_REACT_START = "^1.170.3"
    val TANSTACK_REACT_ROUTER = "^1.172.1"
    val TANSTACK_ROUTER_PLUGIN = "^1.170.3"

    // React Router v7 (Framework mode — what was previously Remix)
    val REACT_ROUTER = "^7.18.8"
    val REACT_ROUTER_DEV = "^7.18.8"
    val REACT_ROUTER_NODE = "^7.18.8"
    val REACT_ROUTER_SERVE = "^7.18.8"

    // Bot detection used by React Router v7's SSR entry. The dev plugin auto-
    // injects this dependency on first run; pre-pinning it keeps `pnpm install
    // --frozen-lockfile` valid for the generated project.
    val ISBOT = "^5.2.10"

    // Astro and the React integration. astro 7.x is the active major;
    // @astrojs/react 7.x and @astrojs/node 11.x are the matching adapters.
    // Held at 7.x or newer because astro 6 pins sharp ^0.34.0, which carries the
    // inherited libvips CVEs in GHSA-f88m-g3jw-g9cj; astro 7 widens the range to
    // include the fixed 0.35.x line. @astrojs/node 11.0.2+ also clears
    // GHSA-r557-wffq-wvrc. Do not move these back to the 6.x/5.x/10.x line.
    val ASTRO = "^7.5.3"

    // Astro 7 -> svgo 4 -> css-select 6 selects domutils 3, which has no patched 3.x release.
    val ASTRO_DOMUTILS = "4.1.2"

    val ASTROJS_REACT = "^7.1.11"
    val ASTROJS_NODE = "^11.2.2"

    // Keep the Waku release candidate exact while its APIs are stabilizing.
    val WAKU = "1.0.0-rc.8"

    // Tauri 2.x desktop runtime. @rescript-tauri/core is a 0.x package, so we
    // pin to ^0.1.x to follow patch updates without auto-adopting breaking
    // 0.minor bumps. @tauri-apps/api / @tauri-apps/cli track Tauri 2.x.
    val RESCRIPT_TAURI_CORE = "^0.1.3"
    val TAURI_APPS_API = "^2.13.0"
    val TAURI_APPS_CLI = "^2.13.1"

    // rescript-tauri plugin bindings — one matching package per
    // `tauri-plugin-*` Rust crate the template registers. Check each binding against
    // its peer range when bumping the corresponding JS SDK.
    val RESCRIPT_TAURI_PLUGIN_OS = "^0.1.3"
    val RESCRIPT_TAURI_PLUGIN_FS = "^0.1.3"
    val RESCRIPT_TAURI_PLUGIN_DIALOG = "^0.1.3"
    val RESCRIPT_TAURI_PLUGIN_CLIPBOARD_MANAGER = "^0.1.3"
    val RESCRIPT_TAURI_PLUGIN_NOTIFICATION = "^0.2.0"
    val RESCRIPT_TAURI_PLUGIN_LOG = "^0.1.3"

    // @tauri-apps/plugin-* JS SDKs (peer deps of the rescript-tauri
    // bindings above). The bindings declare 2.x peer ranges, so we pin
    // to the latest minor of each plugin's 2.x line.
    val TAURI_APPS_PLUGIN_OS = "^2.4.0"
    val TAURI_APPS_PLUGIN_FS = "^2.8.0"
    val TAURI_APPS_PLUGIN_DIALOG = "^2.9.0"
    val TAURI_APPS_PLUGIN_CLIPBOARD_MANAGER = "^2.5.0"
    val TAURI_APPS_PLUGIN_NOTIFICATION = "^2.8.1"
    val TAURI_APPS_PLUGIN_LOG = "^2.10.2"
}
