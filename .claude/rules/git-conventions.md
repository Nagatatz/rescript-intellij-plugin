# Git 規約

## コミットメッセージ

コミットメッセージには以下の絵文字プレフィックスを付与すること:

| 絵文字 | 用途 | 判定条件 |
|-------|------|---------|
| ✨ | 新機能追加 | 新しいファイル追加、または新しい関数/コンポーネントを追加 |
| 🐛 | バグ修正 | 条件分岐の修正、例外処理の追加、既存ロジックの修正 |
| ♻️ | リファクタリング | 関数の抽出・統合、名前変更、構造変更（機能変更なし） |
| 📝 | ドキュメント更新 | `.md` ファイルのみの変更、またはコメントのみの追加・修正 |
| 🎨 | UI やスタイルの改善 | スタイル変更、CSS/レイアウト関連の変更 |
| ⚡ | パフォーマンス改善 | クエリ最適化、キャッシュ追加、アルゴリズム改善 |
| 🔧 | 設定ファイルの変更 | `build.gradle.kts`、`gradle.properties`、設定ファイルの変更 |
| ⬆ | バージョンアップ | `pluginVersion` の更新、リリース用バージョンバンプ |
| ✅ | テスト追加・修正 | テストファイルの追加・修正 |
| 🗑️ | 不要コード削除 | ファイル削除、不要コードの除去（コード量が純減） |

**判定優先順位**: 複数の絵文字が該当する場合、上の表の優先順位に従う（✨ が最優先）。

**フォーマット**: `<絵文字> <動詞で始まる簡潔な英語説明>`

**例**:
- `✨ Add JSX token support to lexer`
- `🐛 Fix PDF parsing error for edge cases`
- `🔧 Configure ktlint and plugin verification`

## コミット粒度

**以下は強制的な行動指示であり、例外なく従うこと。**

コミットは**最低でも機能単位**で分割すること。

**原則:**
- 1つのコミットには1つの論理的な変更のみを含める
- 機能の実装コード + 対応するテスト + plugin.xml 登録は同一コミットに含めてよい
- ドキュメント更新（AGENTS.md, README.md, docs/ 等）は、該当機能のコミットに含めるか、全機能実装後に1つのドキュメント更新コミットとしてまとめる
- Issue の DoD チェックボックスはコミットごとに更新すること
- 独立した機能はそれぞれ個別のコミットにすること（例: 13個の新機能なら13個のコミット）

**例（良い例）:**
```
✨ Add completion confidence for ReScript
✨ Add ReScript-specific live template context
✨ Add enter handler for comment continuation
✨ Add smart join lines handler
📝 Update docs for A-priority features
```

**例（悪い例）:**
```
✨ Add 13 A-priority IDE features  ← 粒度が粗すぎる
```

## ブランチ運用ルール

Milestone と Issue 本文の DoD を確認してから、最新の取り込み先を起点に Issue 番号付きブランチを作る。既定ブランチへの直接コミットは禁止。PR 作成前の独立レビューは `AGENTS.md`、マージと後片付けは `.claude/rules/issue-workflow.md` に従う。

## ブランチ命名規則

| プレフィックス | 用途 | 例 |
|--------------|------|-----|
| `feature/` | 新機能追加 | `feature/123-jsx-highlighting` |
| `fix/` | バグ修正 | `fix/123-lexer-state-reset` |
| `refactor/` | リファクタリング | `refactor/123-token-types` |
| `docs/` | ドキュメント更新 | `docs/123-update-architecture` |
| `test/` | テスト追加・修正 | `test/123-lexer-edge-cases` |
| `chore/` | 設定・依存関係等 | `chore/123-update-dependencies` |
