# AGENTS.md

このファイルがプロジェクトで共有する指示の正本。詳しい手順や設計は作業に必要なものだけ読む。

## モデルと検証

- Claude Code は [v2.1.277 以降の直接読み込み](https://code.claude.com/docs/en/memory#use-agents-md) を使う。新規セッションの `/context all` でこのファイルを確認する。ローカルの `CLAUDE.local.md` や親ディレクトリの設定が優先される場合は、個別に Project instructions を確認する。Codex 等では下記の参照先を必要時に明示的に読む。
- Claude Code での相談や補助的なレビューは Opus 5.5 を第一候補とし、難しい設計判断・長期調査・Opus で解決できないデバッグのみ、利用可能なら Fable 5.2 を検討する。局所修正・機械的調査は安価なモデルまたはコマンドを使う。共有設定でモデル・権限を固定しない。実装・指摘修正と PR 前の独立レビューには、末尾の「GitHub での開発手順」の指定を適用する。
- モデルや自己レビューの結果を合格の根拠にしない。Issue の DoD と実行結果を照合し、失敗・未実行・実機の未確認を分けて記録する。

## プロジェクト概要

ReScript 言語サポートを JetBrains IDE に提供する IntelliJ プラグイン。JFlex レクサーによるシンタックスハイライトと、rescript-language-server (LSP) による意味解析のハイブリッドアーキテクチャを採用。

- 言語: Kotlin + JFlex (Java 生成)
- ビルドシステム: Gradle (Kotlin DSL)
- 対象プラットフォーム: IntelliJ Platform 2026.1.4+（ビルドは 2026.3.2 に対して行う）
- JDK: 25+（2026.2 のバイトコードが Java 25 のため。JDK 21 では javac が読めない）

## ビルド・実行コマンド

```bash
# ビルド / クリーンビルド
./gradlew buildPlugin
./gradlew clean buildPlugin

# 開発用 IDE インスタンス起動（古い jar は prepareSandbox 時に自動除去。完全クリーンは clean runIde）
./gradlew runIde

# IDE fixture + 実CLI の統合回帰テスト（テンプレート全件を起動しない）
./gradlew integrationIdeTest --tests '*RescriptReplIntegrationTest' --no-parallel --max-workers=1
# integrationTest は wizard のテンプレートE2E専用。Kover は統合/UI task を暗黙起動しない。

# UI テスト（runIdeForUiTests で IDE 起動 → 別ターミナルで uiTest、Remote-Robot ポート 8082）
./gradlew runIdeForUiTests
./gradlew uiTest

# テストスイートの切り出し（PR フィードバック高速化用）
./gradlew test -Pscope=fast    # perf / *IntegrationTest / cli/ を除外した unit test 集合
./gradlew test -Pscope=perf    # perf/ 配下のスモークベンチマークのみ
./gradlew test -Pscope=cli     # cli/ 配下の mmdc / dot 結合テストのみ（CLI 不在時は skip）

# ローカルで CI を再現 / テスト + カバレッジ（build/reports/kover/html/index.html）
./gradlew ktlintCheck buildPlugin test koverHtmlReport verifyPluginStructure

# ドキュメント（sphinx-docs/ 内で実行）
cd sphinx-docs && uv sync && make build-all && make serve
```

JFlex レクサー (`RescriptFlexLexer.java`) は `generateRescriptLexer` タスクで自動生成される（`.gitignore` 対象・手動生成不要・直接編集禁止）。`Rescript.flex` を編集すること。

CI/CD uses 12 GitHub Actions workflows (CI / Release / Docs / CodeQL / Integration Tests / OS Matrix / Monthly Verify / IntelliJ Platform Watch / Template Versions Outdated / Dependabot PR event / Dependabot Discord Notify / Java Setup Smoke). See `.github/workflows/` and `docs/repository-structure.md`.

## アーキテクチャ

3 レイヤーのハイブリッド構成。完全な機能カタログ・パッケージ対応・Extension Point マップは必要時に以下を参照する（常時ロードしない）:

- パッケージ構成と各機能の責務: `docs/repository-structure.md`
- 機能カテゴリ別の設計解説と EP マップ: `docs/functional-design.md`
- ユーザー向け機能サマリ: `README.md` の Features セクション
- LSP 非接続時の機能別フォールバック: `docs/lsp-fallback-matrix.md`

- **レイヤー 1: 言語基盤（内蔵）** — JFlex レクサー (`Rescript.flex`)、軽量パーサー (`RescriptParser.kt`、トップレベル宣言 + JSX 構造のみ認識)、PSI ツリー、PSI Stub Index (`indexing/`)、ストラクチャービュー (`structure/`)。
- **レイヤー 2: LSP 統合** — IntelliJ Platform LSP API 経由で `@rescript/language-server` を stdio 起動。補完・診断・定義ジャンプ・ホバー・参照検索・インレイヒント・Signature Help・セマンティックトークン。モノレポ対応は `RescriptWorkspaceDiscovery`。カスタムリクエスト/通知は `RescriptLanguageServer.kt` / `RescriptLsp4jClient.kt`。
- **レイヤー 3: IDE 統合機能** — Intention / Inspection / 補完 / ナビゲーション / 各種 ToolWindow（Variant Flow・Module Dependency Diagram・Type Impact・Notebook・Interop Risk・Type Coverage 等）/ Project Wizard（22 テンプレート）。個々の機能の実装詳細は `docs/repository-structure.md` のパッケージ表を参照。

## 開発規約

- パッケージ: `com.rescript.plugin.*` / プラグイン ID: `com.rescript.plugin`
- Extension Point の登録は `plugin.xml`（オプション依存は `META-INF/rescript-*.xml` に分離）
- 新機能は既存のファイル構成（`highlight/`, `lang/`, `lsp/` 等）に従う
- レクサーにトークンを追加する場合は `Rescript.flex` と `RescriptTokenTypes.kt` の両方を更新する
- テストは `src/test/` に配置する
- **コミットは最低でも機能単位で分割する**（複数の独立した機能を 1 コミットにまとめることは禁止）

### 常時適用される規約 (rules)

次の規約は実装時に適用する。作業を始める前に関連する本文を確認する。

- `.claude/rules/testing.md`
- `.claude/rules/code-comments.md`
- `.claude/rules/deprecated-api.md`
- `.claude/rules/git-conventions.md`

### フェーズ起動時に必ず Read する規約（遅延ロード）

以下はワークフローの**特定フェーズでのみ**必要なため、該当フェーズの直前に必ず Read すること。トリガーは強制であり、詳細チェックリストの本文は都度参照する（常時ロードのコンテキスト肥大を防ぐため）。

| トリガー | 必ず Read する規約 |
|---------|------------------|
| **コード変更を伴う指示を受けたら、1 行も書く前に** | `.claude/rules/issue-workflow.md`（Issue 確認・起票・DoD チェックリスト記載・worktree） |
| **コミット / マージの直前** | `.claude/rules/definition-of-done.md`（Phase 1〜5 の全チェック索引。`definition-of-done-check` スキルでも代替可） |

### 状況依存で参照する規約・スキル

以下は常時ロードせず、該当作業時に参照する（`.claude/rules/` を Read、または対応スキルが自動発火する）。索引は `.claude/rules/README.md`。

| 領域 | 参照先 |
|------|--------|
| ドキュメント同期・日本語訳 | `.claude/rules/documentation.md` / `docs-lint` / `sphinx-po-ja-sync` スキル |
| ロードマップ表のフォーマット | `.claude/rules/roadmap-format.md` |
| リリース手順 | `.claude/rules/release.md` / `intellij-release-flow` スキル |
| 図表作成 | `.claude/rules/diagram-rules.md` |
| GitHub Actions ピン留め | `.claude/rules/github-actions-pinning.md` |
| audit / カバレッジ調査の二段検証 | `.claude/rules/audit-tasks.md` |
| 英語/日本語の使い分け | `.claude/rules/language.md` |
| コンテキスト管理・自動化レシピ | `.claude/rules/context-management.md` / `automation-playbooks.md` |

## 重要な注意事項

- `RescriptFlexLexer.java` は自動生成ファイル。直接編集せず `Rescript.flex` を編集する
- LSP 機能は `@rescript/language-server` が利用可能な環境でのみ動作する
- `pluginSinceBuild` は `gradle.properties` で管理（`pluginUntilBuild` は前方互換性のため意図的に未設定）
- Gradle Configuration Cache が有効化されている
- ロードマップ（将来機能一覧）は `docs/product-requirements.md` を参照

## コンテキスト管理

コンパクション時は常に以下を保持すること:

- 現在の作業ブランチと worktree のパス
- 現在対応中の Issue 番号と、その DoD チェックリストの進捗
- 現在のセッション内で変更・新規作成したファイルの一覧
- 発生したビルドエラー・テスト失敗の内容

Task ツール（サブエージェント）使用時、`run_in_background` は **明示的に指示された場合のみ** 使用する。

### ビルド/テスト出力の抑制（コンテキスト保全）

`./gradlew buildPlugin` / `test` / `koverHtmlReport` 等は数千〜数万トークンの出力を生み、長セッションでコンテキストを急速に消費しコンパクションを早める。以下を徹底すること:

- 結果の成否だけ知りたい場合は、出力をファイルにリダイレクトし末尾のみ読む:
  `log=$(mktemp); ./gradlew test > "$log" 2>&1; rc=$?; tail -40 "$log"; test "$rc" -eq 0`
- 失敗時のみ詳細を追う。成功時は `tail` の数行で確認を終える
- 全テストではなくスコープを絞る（`./gradlew test -Pscope=fast`）
- 大量出力が予想されるコマンドは原則 `tail` / `grep` で必要箇所だけを取り込み、全文を会話に流し込まない

## セキュリティ

- 外部入力（LSP サーバーレスポンス、ファイルシステムパス、JSON 設定のパース結果）はすべて検証する
- 外部プロセスの実行には `ProcessBuilder` に明示的な引数リストを渡す。ユーザー入力をコマンド文字列に連結しない
- ユーザー向け UI 要素やエラーメッセージに絶対パスを露出させない
- LSP レスポンス由来のファイルパスは、ファイル操作前にサニタイズする

## プロジェクトの検証基準

- プロパティベースドテスト、ミューテーションテスト、形式仕様の機械検証を、いずれもプロジェクトの検証として持つ。既存コード全体への適用ではなく、影響の大きい境界・状態遷移を優先し、対象・コマンド・成果物・未対応範囲を Issue / PR に明記する。
- プロパティ試験は乱数 seed と反例を再現できる形で記録する。ミューテーションは対象を絞り、生存変異を確認する。形式手法は不変条件とモデルの仮定を明記し、実装との対応を回帰テストで別に確かめる。有限モデル検査を実装全体の証明と呼ばない。
- この方針があるだけでは導入済みとしない。未導入や実行できない場合はブロッカーと次の作業を Issue に残す。


<!-- claude-project-template:github-workflow sha256=2dde8dd3305cf96fa43f4268842f8db1-9c534a68b6a49ebd66b6e92961c6633b -->

## GitHub での開発手順

1. **優先順位を確かめる。** GitHub Milestone の目標と優先順、各 Issue の依存関係を読み、着手する Issue を決める。該当するものが無ければ作成してマイルストーンに紐付ける。優先順位が不明なら依頼者に確認する。
2. **Issue を作業の唯一の正本にする。** 背景・対象範囲・対象外を書き、本文の `## DoD` に完了条件を一つずつ `- [ ] 条件。確かめ方: コマンドと期待結果` の形で書いて合意する。進捗は確認できた項目だけ `[x]` にする。方針を決めたら、選んだ案、見送った案、理由を Issue の本文かコメントに残す。会話や `.steering/`、`tasklist.md` に別の正本を作らない。
3. **Issue ごとにブランチを分ける。** 最新の取り込み先から `feature/123-export` や `fix/124-empty-input` のように Issue 番号を含むブランチを切る。並行作業は worktree も分ける。既定ブランチに直接コミットせず、別件の変更を混ぜない。
4. **実装して検証する。** 実装と指摘の修正は Codex GPT-6.3-Astra（effort `max`）が担当する。テストと文書も更新し、DoD の確認手順とプロジェクトのテスト・lint・ビルドを実行する。変更した操作は実際に試す。結果を確認して対象の変更だけをコミットする。
5. **PR 作成前に独立レビューを受ける。** draft も対象。新規・既存の導入先とも、`auto-pr-description.yml` など PR 本文を自動で上書きする処理が有効・不明なら、管理者が無効化を確認するまで作成を保留する。最新の base を取得し、base と HEAD の SHA を固定する。実装の会話を引き継がない別の Codex GPT-6.2-Sol を `codex exec -m gpt-6.2-sol -s read-only --effort high -` で起動し、`git diff <base SHA>...<head SHA>` の全差分、最新の Issue 本文の DoD、検証結果を標準入力で渡す。標準エラーの実行ヘッダでモデル・effort・読み取り専用設定を確かめ、終了値と回答の判定も確認する。各条件の充足、回帰、テスト漏れを点検させ、編集や投稿はさせない。指摘を直したら再検証し、新しい SHA で Sol の再レビューを受ける。作成直前に base・head・DoD を照合し、変わっていればやり直す。指定モデルが使えない、判定できない、要修正が残る場合は代用せず、PR 作成を止めて報告する。
6. **PR に変更と検証の証拠を書く。** `Closes #123` で Issue と結ぶ。分割した途中の PR は `Refs #123` と対象の DoD 項目を書く。変更点、影響、条件ごとの検証コマンドと結果、失敗・未実施と理由、Sol が確認した base・head の SHA、判定、指摘への対応と再確認結果を記載する。判断理由は Issue へリンクする。作成直後に実際の両ブランチ名・両 SHA と最新の DoD を照合し、作成時の処理が終わった後にも Issue へのリンクと必須の記録が本文に残ることを確認する。不一致・欠落があれば draft を保ち、再検証・再レビュー後に本文を更新する。追加修正も同じ手順で確認し、記録を更新する。マージは承認と必要な検査が揃ってから行う。
