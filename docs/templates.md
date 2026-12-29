# Project Wizard テンプレート一覧

Project Wizard が提供する 22 種類のプロジェクトテンプレートの開発者向け参照資料。ユーザー向けのスクリーンショット・カード表示・ガイドは [sphinx-docs/user/templates/index.md](../sphinx-docs/user/templates/index.md) を参照。

## コンパイラの選択

既定の ReScript 12 を使う場合はチェックを外したままにします。**Use ReScript 13.0.0-alpha.7 (preview)** を選択すると、コンパイラとランタイムが同じプレビュー版に固定されます。

既定の構成では 22 種類のうち 20 種類でプレビュー版を選択できます。Tauri と ResX は依存ライブラリの制約で 12 を使用します。入力検証には Zod、Full Stack の API には REST を選択してください。非対応の構成に切り替えるとチェックが外れ、理由が表示されます。既存のプロジェクトには影響しません。

プレビュー版は各パッケージの `@rescript/core` と `-open RescriptCore` を除外します。npm で React を使う場合のみ、`@rescript/react` のランタイムに限定して `overrides` を設定します。

## テンプレート一覧

| # | 表示名 | カテゴリ | 用途 | 主な同梱要素 |
|---|---|---|---|---|
| 1 | Basic | Basic | Node.js 向け最小構成 | `Args`（argv parse）、`Files`（`node:fs/promises`） |
| 2 | npm Library | Library | npm 公開ライブラリ | Vitest、`fetchWithTimeout`、`pnpm publish` 対応 |
| 3 | CLI Tool | Tool | CLI ツール | サブコマンドディスパッチ（`greet`/`init`）、`Commands/` 構成 |
| 4 | Vite + React | Frontend | React SPA | Vite+、`useState`、`fetch('/api/greet')`、`src/Api.res` |
| 5 | Next.js | Frontend | SSR / App Router | Server Component + Client Component + Route Handler、`genType` |
| 6 | Electron | Desktop | デスクトップアプリ | `preload.cjs` + `contextBridge` + `ipcMain.handle` |
| 7 | Tauri | Desktop | Rust ベースの軽量デスクトップアプリ | `@rescript-tauri/core` + `src-tauri/` Rust 骨組み、`#[tauri::command]` サンプル |
| 8 | React Native (Expo) | Mobile | Expo ベース RN アプリ | TODO リスト（`useState` + `FlatList` + `TextInput` + `Button`） |
| 9 | React Native (Community CLI) | Mobile | bare workflow RN | `android/` `ios/` ディレクトリ同梱、ネイティブコード直接編集可 |
| 10 | Hono (Node.js) | Backend | REST API | Drizzle(SQLite) + Zod + `@hono/zod-openapi` + Scalar UI at `/docs` |
| 11 | Hono GraphQL | Backend | GraphQL API | `graphql-yoga` + GraphiQL + Drizzle + `scripts/docs-graphql.mjs` |
| 12 | Hono + Inertia (React) | Full Stack | server-driven SPA | `@hono/inertia` + `@inertiajs/react` v3 + Vite+ (`vp dev` / `vp build` / `vp test` / `vp check`)、サンプル Home / About、JS シム経由の page resolver |
| 13 | Cloudflare Workers | Serverless | エッジ関数 | `wrangler.jsonc`、KV バインディング（`src/Kv.res`） |
| 14 | AWS Lambda | Serverless | Lambda 関数 | API Gateway ハンドラ、DynamoDB レシピ同梱 |
| 15 | Google Cloud Run | Serverless | コンテナサービス | `Dockerfile`、Cloud SQL レシピ同梱 |
| 16 | Monorepo | Full Stack | pnpm/npm/yarn workspace | `packages/{shared,server,client}`、workspace protocol 型共有 |
| 17 | Full-Stack | Full Stack | 単一パッケージの統合構成 | `src/{shared,server,client}`、Hono + Drizzle + Vite+ React |
| 18 | res-x (HTMX on Bun) | Full Stack | Bun + Vite + HTMX サーバドリブン SPA | `rescript-x` + `rescript-bun`、Counter + Todo フォーム、`Validation.res` (zod/sury) |
| 19 | TanStack Start | Frontend | 型志向フルスタック React | `@tanstack/react-start` + `@tanstack/react-router`、Server Function サンプル、`src/` ソース |
| 20 | Remix / React Router v7 | Frontend | SSR + loader/action モデル | `@react-router/dev` Vite プラグイン、ReScript loader、`app/` ソース |
| 21 | Astro | Frontend | コンテンツ志向 SSG/SSR + React Islands | `@astrojs/react`、Static + Counter Island、`@astrojs/node` adapter |
| 22 | Waku | Frontend | RSC-first React フレームワーク | Server Component + `"use client"` TSX ラッパー越しの Client Component |

テンプレート定義は `src/main/kotlin/com/rescript/plugin/wizard/ProjectTemplate.kt`、ファイル生成は `wizard/templates/` 配下。テンプレート 19–22 はフレームワーク自体がデータレイヤーを持つため Validation library 選択 UI を表示せず (`supportsValidationSelection = false`)、`Validation.res` も生成しない。

## 全テンプレート共通の同梱要素

| 要素 | 内容 |
|---|---|
| パッケージマネージャ | npm / pnpm / yarn から選択可（デフォルト **pnpm**）。`package.json` の `packageManager` フィールドと README コマンドに反映 |
| テスト | Vitest スモークテスト（`test` + `test:coverage` スクリプト、`__tests__/*.test.mjs`） |
| ライセンス | `LICENSE`（MIT） |
| Node.js バージョン | `.nvmrc` |
| GitHub Actions | `.github/dependabot.yml`、CI ワークフロー |

## グループ別の追加同梱要素

| グループ | 追加要素 |
|---|---|
| Hono 系 テンプレ（10, 11, 12, 13, 16 backend, 17 backend） | `app.onError` グローバルエラーハンドラ、`app.request()` ベースのルートテスト |
| DB/PORT を使う テンプレ（10, 11, 12, 16, 17） | `.env.example` |
| Monorepo | workspace 横断テスト (`pnpm -r run test` 等) |
| React Native 2 テンプレ（8, 9） | filesystem smoke test（JS ランタイム非依存） |
| Hono + Inertia (12) | `@hono/inertia` ミドルウェア配線、`InertiaBindings.res` (Link/usePage/createInertiaApp)、`pages.js` シム (`import.meta.glob`) |
| Tauri (7) | `src-tauri/` Rust 骨組み（`greet` / `get_info` コマンド）、`tauri.conf.json` の `beforeDevCommand` / `beforeBuildCommand` を選択 PM で組み立て、CSP プリ配線 |
| res-x（18） | `jsx.module=Hjsx` / `-open ResX.Globals` を `rescript.json` にプリ配線、HTMX CDN スクリプト |

## バージョン管理

依存パッケージバージョンは `src/main/kotlin/com/rescript/plugin/wizard/templates/TemplateVersions.kt` で一元管理する。テンプレート側で個別にバージョンをハードコードしないこと。

Expo では SDK 58 に対応する React Native を `EXPO_REACT_NATIVE` で固定し、bare CLI の `REACT_NATIVE` と分ける。Astro では `svgo` 経由の `domutils` を修正版 4.1.2 に固定する。pnpm は `pnpm-workspace.yaml`、Yarn は `resolutions`、npm と Bun は `overrides` を利用する。

PR、月次検証、リリースは `.github/actions/template-audit` で合成依存ツリーを監査する。異なるバージョンは npm の別名で両方解決する。テンプレートごとの実際の依存経路は CI の `integration-test-results` 内の `template-dependencies` に保存する。`pnpm-lock.yaml` と `dependencies.json` を照合し、対象パッケージが `dependencies`（実行時）と `devDependencies`（開発用）のどちらから参照されるか確認する。依存経路の存在だけでは脆弱な処理が実行されるかどうかは判定できない。

[2026年12月28日の監査結果](../verification/template-audit.md) に、各生成先の依存経路、解決版、各アドバイザリの修正版を記録した。

## 統合テスト

- `./gradlew integrationTest` — 全テンプレートを生成 → `pnpm install` → `rescript build` で動作確認
- `.github/workflows/integration-tests.yml` — nightly + manual で実行

## Vite+ 採用部分の注意点

Vite + React, Electron, Tauri, Hono + Inertia, Monorepo and Full-Stack use Vite+. When updating `TemplateVersions.kt`, run `npm view vite-plus@<version> dependencies.vite dependencies.vitest`. Pin the CLI, the reported core alias and the matching core package exactly. Match Vitest and its coverage provider to the bundled version. Run the generated projects with both Zod and Sury to check the update.

Expo and the bare React Native template follow different release schedules. Use the React Native version in the Expo package's `bundledNativeModules.json` for Expo. Keep the bare template's Metro, Babel and TypeScript configuration packages on the same release as React Native.

## 新規テンプレート追加手順

1. `ProjectTemplate.kt` に enum エントリを追加
2. `wizard/templates/<Name>TemplateFiles.kt` を作成しファイル生成を実装
3. `TemplateVersions.kt` に必要な依存バージョンを集約
4. 本ドキュメント・`sphinx-docs/user/templates/index.md`・`AGENTS.md` のテンプレート一覧を更新
5. `integrationTest` を追加し nightly CI で動作確認
