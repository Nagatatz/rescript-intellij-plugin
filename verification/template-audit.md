# Wizard dependency verification on 2026-12-28

[Issue #113](https://github.com/Nagatatz/rescript-intellij-plugin/issues/113)
tracks the generated dependency trees and the shared release check.

The [December monthly run](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/46756070283)
blocked three advisories on @graphql-tools/utils, ws and zod. Repeating the old
manifest audit on December 28 found four blocking advisories. The registry had
resolved a patched ws and reported two domutils advisories. The older
@graphql-tools/utils advisory was still allowed. The old exceptions for
node-forge and braces were also removed.

The updated synthetic manifest combined 78 dependencies. With the empty allowlist,
npm audit reported 0 critical, 0 high and 21 moderate vulnerabilities. This is a
single audit of the npm lock. We checked each generated pnpm lock against the
affected ranges below. Different peer and optional dependency resolution can
produce different versions. For example, node-forge resolved to 1.4.5 in Expo
and 1.5.0 in npm. Both are above the affected range.

## Advisory comparison

All resolved versions in the table are outside the active affected ranges.
GitHub [withdrew the braces advisory](https://github.com/advisories/GHSA-vfj7-8cjw-p6xm)
on 2026-10-23. Version 3.0.3 remains in the tree and has no listed patch for that report.

| Package | Advisory | Affected range | First patch | pnpm versions | npm versions |
|---|---|---|---|---|---|
| `ws` | [GHSA-37g9-w4hg-h9qr](https://github.com/advisories/GHSA-37g9-w4hg-h9qr) | `< 5.2.8` | 5.2.8 | Absent | Absent |
| `ws` | [GHSA-37g9-w4hg-h9qr](https://github.com/advisories/GHSA-37g9-w4hg-h9qr) | `>= 6.0.0, < 6.2.7` | 6.2.7 | 6.2.9 | 6.2.9 |
| `ws` | [GHSA-37g9-w4hg-h9qr](https://github.com/advisories/GHSA-37g9-w4hg-h9qr) | `>= 7.0.0, < 7.5.14` | 7.5.14 | 7.5.16 | 7.5.16 |
| `ws` | [GHSA-37g9-w4hg-h9qr](https://github.com/advisories/GHSA-37g9-w4hg-h9qr) | `>= 8.0.0, < 8.23.0` | 8.23.0 | 8.23.1, 8.23.4 | 8.23.1, 8.23.4 |
| `domutils` | [GHSA-42h4-gpjh-8xhf](https://github.com/advisories/GHSA-42h4-gpjh-8xhf) | `>= 1.3.0, <= 4.0.2` | 4.1.0 | 4.1.2 | 4.1.2 |
| `domutils` | [GHSA-67qx-9g9r-35qr](https://github.com/advisories/GHSA-67qx-9g9r-35qr) | `>= 2.8.0, <= 4.0.2` | 4.1.0 | 4.1.2 | 4.1.2 |
| `@graphql-tools/utils` | [GHSA-7mx3-vvmw-hjmv](https://github.com/advisories/GHSA-7mx3-vvmw-hjmv) | `<= 12.0.0` | 12.0.1 | 12.1.0, 13.2.4 | 12.1.0, 13.2.4 |
| `node-forge` | [GHSA-86w9-cpqp-85rv](https://github.com/advisories/GHSA-86w9-cpqp-85rv) | `<= 1.4.0` | 1.4.1 | 1.4.5 | 1.5.0 |
| `@graphql-tools/utils` | [GHSA-c4qx-w738-7hr3](https://github.com/advisories/GHSA-c4qx-w738-7hr3) | `>= 10.10.1, <= 12.0.1` | 12.0.2 | 12.1.0, 13.2.4 | 12.1.0, 13.2.4 |
| `zod` | [GHSA-mrhx-c7xc-m3w5](https://github.com/advisories/GHSA-mrhx-c7xc-m3w5) | `< 4.6.6` | 4.6.6 | 4.6.6, 4.6.7 | 4.6.6, 4.6.7 |
| `braces` | [GHSA-vfj7-8cjw-p6xm](https://github.com/advisories/GHSA-vfj7-8cjw-p6xm) | `<= 3.0.3` | Withdrawn | 3.0.3 | 3.0.3 |

## Project coverage

[Integration run 52211098060](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52211098060)
saved 44 pnpm locks and recursive dependency lists in the `template-dependencies`
artifact. The five original targets occurred on 163 paths in the installed trees.
All 11 package and version pairs were present in the synthetic lock. We also
followed every workspace importer's dependencies through pnpm lock snapshots,
including optional edges, adding braces and node-forge to this check.
The lock can contain more paths than the local install.

Each P number links a project and scope to a representative path in the next
table. A dash means none of the seven packages is reachable from those roots.
Runtime means a dependency of a production root. A build tool on that path
may only run at build time. This check establishes dependency reachability.
It does not establish execution of vulnerable APIs or test native devices.

| Generated project | Runtime roots | Development roots |
|---|---|---|
| `demo-astro-sury` | P6, P25 | — |
| `demo-astro-zod` | P6, P25 | — |
| `demo-aws_lambda-sury` | — | — |
| `demo-aws_lambda-zod` | P26 | — |
| `demo-basic-sury` | — | — |
| `demo-basic-zod` | P26 | — |
| `demo-cli_tool-sury` | — | — |
| `demo-cli_tool-zod` | P26 | — |
| `demo-cloudflare_workers-sury` | — | P14, P21 |
| `demo-cloudflare_workers-zod` | P26 | P14, P21 |
| `demo-electron-sury` | — | P18 |
| `demo-electron-zod` | P26 | P18 |
| `demo-full_stack-sury` | P16 | P18 |
| `demo-full_stack-zod` | P16, P26 | P18 |
| `demo-google_cloud_run-sury` | — | — |
| `demo-google_cloud_run-zod` | P26 | — |
| `demo-hono-sury` | P16, P22 | — |
| `demo-hono-zod` | P16, P26 | — |
| `demo-hono_graphql-sury` | P1, P16 | P2, P15 |
| `demo-hono_graphql-zod` | P1, P16, P26 | P2, P15 |
| `demo-hono_inertia-sury` | P16 | P18 |
| `demo-hono_inertia-zod` | P16, P26 | P18 |
| `demo-monorepo-sury` | P20 | P19 |
| `demo-monorepo-zod` | P20, P27 | P19 |
| `demo-nextjs-sury` | — | — |
| `demo-nextjs-zod` | P26 | — |
| `demo-npm_library-sury` | — | — |
| `demo-npm_library-zod` | P26 | — |
| `demo-react_native-sury` | P7, P9, P13, P17 | — |
| `demo-react_native-zod` | P7, P9, P13, P17, P26 | — |
| `demo-react_native_cli-sury` | P4, P8, P11, P13 | P3, P10, P12 |
| `demo-react_native_cli-zod` | P4, P8, P11, P13, P26 | P3, P10, P12 |
| `demo-remix_rr_v7-sury` | — | — |
| `demo-remix_rr_v7-zod` | — | — |
| `demo-res_x-sury` | P5 | — |
| `demo-res_x-zod` | P5, P26 | — |
| `demo-tanstack_start-sury` | P23 | P24 |
| `demo-tanstack_start-zod` | P23 | P24 |
| `demo-tauri-sury` | — | P18 |
| `demo-tauri-zod` | P26 | P18 |
| `demo-vite_react-sury` | — | P18 |
| `demo-vite_react-zod` | P26 | P18 |
| `demo-waku-sury` | — | — |
| `demo-waku-zod` | — | — |

## Representative paths

A path starts at a workspace root. The table includes React Native to distinguish
the Expo and bare CLI versions. The active advisories above are keyed by the
package at the end of each path.

| ID | Resolved version | Path |
|---|---|---|
| P1 | 12.1.0 | `. > graphql-yoga > @graphql-tools/utils` |
| P2 | 13.2.4 | `. > @graphql-tools/graphql-file-loader > @graphql-tools/utils` |
| P3 | 3.0.3 | `. > @react-native/metro-config > metro-config > metro > metro-file-map > micromatch > braces` |
| P4 | 3.0.3 | `. > react-native > @react-native/community-cli-plugin > metro > metro-file-map > micromatch > braces` |
| P5 | 3.0.3 | `. > rescript-x > fast-glob > micromatch > braces` |
| P6 | 4.1.2 | `. > astro > svgo > css-select > domutils` |
| P7 | 1.4.5 | `. > expo > @expo/cli > node-forge` |
| P8 | 0.85.3 | `. > react-native` |
| P9 | 0.88.2 | `. > react-native` |
| P10 | 6.2.9 | `. > @react-native-community/cli > @react-native-community/cli-server-api > ws` |
| P11 | 6.2.9 | `. > react-native > @react-native/community-cli-plugin > @react-native-community/cli > @react-native-community/cli-server-api > ws` |
| P12 | 7.5.16 | `. > @react-native/metro-config > metro-config > metro > ws` |
| P13 | 7.5.16 | `. > react-native > ws` |
| P14 | 8.23.1 | `. > wrangler > miniflare > ws` |
| P15 | 8.23.4 | `. > @graphql-markdown/cli > graphql-config > @graphql-tools/url-loader > @graphql-tools/executor-graphql-ws > graphql-ws > ws` |
| P16 | 8.23.4 | `. > @libsql/client > @libsql/hrana-client > @libsql/isomorphic-ws > ws` |
| P17 | 8.23.4 | `. > expo > @expo/cli > ws` |
| P18 | 8.23.4 | `. > vite-plus > @vitest/browser > ws` |
| P19 | 8.23.4 | `packages/client > vite-plus > @vitest/browser > ws` |
| P20 | 8.23.4 | `packages/server > @libsql/client > @libsql/hrana-client > @libsql/isomorphic-ws > ws` |
| P21 | 4.6.6 | `. > wrangler > miniflare > zod` |
| P22 | 4.6.7 | `. > @scalar/hono-api-reference > @scalar/client-side-rendering > @scalar/types > zod` |
| P23 | 4.6.7 | `. > @tanstack/react-start > @tanstack/start-plugin-core > zod` |
| P24 | 4.6.7 | `. > @tanstack/router-plugin > zod` |
| P25 | 4.6.7 | `. > astro > zod` |
| P26 | 4.6.7 | `. > zod` |
| P27 | 4.6.7 | `packages/server > zod` |
