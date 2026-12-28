# バージョン情報

プラグインのバージョン・IDE 互換性・リリース履歴の参照先をまとめる。バージョン情報が 4 ファイルに分散していたため、**本ドキュメントを単一情報源**とする。

## 現行バージョン

| 項目 | 値 | 取得元 |
|---|---|---|
| プラグインバージョン | `pluginVersion` の値 | `gradle.properties` |
| 対象 IDE バージョン (下限) | IntelliJ Platform 2026.1.4+（`sinceBuild = 261.26222`。理由は [architecture.md](architecture.md#pluginsincebuild-が-202614-である理由) 参照） | `gradle.properties` |
| 対象 IDE バージョン (上限) | 未設定（理由は [architecture.md](architecture.md#pluginuntilbuild-を設定しない理由) 参照） | `gradle.properties` |
| ビルド対象プラットフォーム | 2026.2.3 | `gradle.properties` の `platformVersion` |
| JDK | 25 以上 | `build.gradle.kts` |

最新バージョンは [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/com.rescript.plugin) または [GitHub Releases](https://github.com/Nagatatz/rescript-intellij-plugin/releases) で確認できる。

## CI Java setup

GitHub Actions workflows use `actions/setup-java@v6` with Eclipse Temurin JDK 25. The major tag follows the official-actions pinning policy; the latest stable release checked on 2026-10-10 is [v6.0.1](https://github.com/actions/setup-java/releases/tag/v6.0.1). Both v5 and v6 use Node 24. The [v6 documentation](https://github.com/actions/setup-java/blob/v6/README.md) requires runner v2.327.1 or later.

The workflows retain their existing inputs and use `gradle/actions/setup-gradle` for Gradle caching. They do not enable setup-java dependency or JDK cache inputs. With signature verification omitted, v6 reports verification failures as warnings; setting it explicitly to `true` makes failures fatal. Java Setup Smoke checks JDK 25, tool-cache reuse and the Gradle launcher sequentially on Linux, macOS and Windows. It does not publish, run plugin runtime smoke or prove every download/signature path. Release workflow changes are reviewed statically and through the same setup inputs; Release is not dispatched for validation.

## CI workflow lint

The CI actionlint job adopts [reviewdog/action-actionlint v1.73.4](https://github.com/reviewdog/action-actionlint/releases/tag/v1.73.4) at commit `d290e336d5a743810aef4404f757dc862276d2ae`. This is the commit reached by peeling its annotated release tag, not the tag object itself. The latest stable checked on 2026-10-10 is [v1.80.0](https://github.com/reviewdog/action-actionlint/releases/tag/v1.80.0); it is not adopted by this update.

Compared with v1.73.2, the candidate retains the same [inputs and defaults](https://github.com/reviewdog/action-actionlint/blob/v1.73.4/action.yml) and [entrypoint](https://github.com/reviewdog/action-actionlint/blob/v1.73.4/entrypoint.sh). The action container digest changes to `sha256:0a3b73c58e1a6eb9d050e97996364f8ae1b3995d6d2b2f1c48beecfd3c32b4c2`; the Python 3.14.7/Alpine 3.24 base version stays the same with an updated base digest. Upstream install scripts are unchanged.

The CI actionlint job pins `reviewdog/action-actionlint` to commit `d290e336d5a743810aef4404f757dc862276d2ae` (v1.73.4). This is a Docker action on GitHub-hosted Ubuntu, with a digest-pinned container. It does not use the Node runtime; the workflow Node 24 setting applies to JavaScript actions separately.

The job retains `github-pr-review` reporting and `fail_level: error`. The default `github.token` is passed to reviewdog; permissions remain `contents: read` and `pull-requests: write` for that job. No additional token or permission is required by this update. The existing `file` filter and error report level are unchanged.

Validate the updated commit in a fresh PR CI run, recording the resolved container digest and tool versions. A successful run without findings does not prove review-comment creation or write access on fork PRs. Do not increase permissions or use `pull_request_target` to bypass a restricted token. Workflow lint does not establish plugin runtime compatibility.

## CI documentation setup

The Docs workflow adopts [setup-uv v10.1.0](https://github.com/astral-sh/setup-uv/releases/tag/v10.1.0) at commit `bec219d24cd3e171d82865faccec33120bb574f4`. The latest stable checked on 2026-10-10 is [v10.3.0](https://github.com/astral-sh/setup-uv/releases/tag/v10.3.0); it is not adopted by this update. Both v10.0.1 and v10.1.0 use Node 24 and have the same inputs/defaults. v10.1.0 adds NO_PROXY support, download checksum verification through Astral version metadata and an unused Python-runtime identity output.

The Docs workflow pins `astral-sh/setup-uv` to commit `bec219d24cd3e171d82865faccec33120bb574f4` (v10.1.0), following the third-party action pinning policy. The action uses Node 24 on GitHub-hosted Ubuntu runners. Its pin selects the setup action, not the uv executable: the existing latest-uv selection and project Python requirements are retained.

Each documentation job uses `uv sync --locked` and checks that `pyproject.toml` and `uv.lock` remain unchanged. An outdated lock fails installation instead of being regenerated in CI. Explicit `enable-cache: true` is retained; the default dependency glob includes `sphinx-docs/uv.lock`. Python caching and cache pruning remain disabled. A cache miss is valid and does not relax the lock check. See the [official cache documentation](https://github.com/astral-sh/setup-uv/blob/v10.1.0/docs/caching.md) for restore/save keys. Cache state is checked in new-head CI; a previous successful PR head is not evidence for the updated pin.

Changes to the Docs workflow itself trigger its PR validation, including lint, tests, translations, English/Japanese builds and accessibility checks. PR runs do not deploy Pages. This Linux documentation validation does not establish plugin physical or interactive runtime compatibility.

## バージョニング方針

[セマンティックバージョニング](https://semver.org/lang/ja/) (`MAJOR.MINOR.PATCH`) に従う:

- **PATCH** — バグ修正、リファクタリング、ドキュメント更新
- **MINOR** — 新機能追加、後方互換性のある変更
- **MAJOR** — 破壊的変更

リリース手順の詳細は [.claude/rules/release.md](../.claude/rules/release.md) を参照。

## 情報源の住み分け

| 情報の種類 | 参照先 |
|---|---|
| 現行バージョン番号 | `gradle.properties` の `pluginVersion` |
| バージョンごとの詳細な機能リリースノート（ユーザー向け） | [sphinx-docs/user/version-matrix.md](../sphinx-docs/user/version-matrix.md) |
| Marketplace に表示される変更履歴 | `src/main/resources/META-INF/plugin.xml` の `<change-notes>` |
| GitHub Release の自動生成ノート | [GitHub Releases](https://github.com/Nagatatz/rescript-intellij-plugin/releases) |
| IDE 互換性マトリックス | [sphinx-docs/user/version-matrix.md](../sphinx-docs/user/version-matrix.md) の IDE Compatibility セクション |
| 過去リリースの日付・タグ | Git タグ (`git tag -l 'v*'`) および GitHub Releases |

## リリース運用

リリース手順とカバレッジラチェットポリシーは [.claude/rules/release.md](../.claude/rules/release.md) に記載。主要なルール:

- `plugin.xml` の `<change-notes>` は **タグ作成前に必ず更新**してからコミットする（パブリッシュ後のアーティファクトに焼き込まれるため、リリース後の修正は反映されない）
- タグは **アノテーション付きタグ** (`git tag -a`) のみ使用。軽量タグは禁止
- PR 統合後は同じ SHA の `main` の CI 成功を確認し、[リリース規約](../.claude/rules/release.md) の SHA 照合と一括プッシュの手順に従う
- `kover.reports.verify.rule.minBound` はリリースごとに実測値 -3% で更新し、前バージョンから下げない（ラチェット）

## 変更履歴の閲覧方法

| 目的 | 操作 |
|---|---|
| Marketplace 上の変更履歴を見る | Marketplace プラグインページの「What's New」タブ |
| ローカルで変更履歴を確認する | `src/main/resources/META-INF/plugin.xml` の `<change-notes>` を閲覧 |
| コミット粒度で変更を確認する | `git log <前タグ>..HEAD --oneline` |
| GitHub 上で差分を確認する | [Compare](https://github.com/Nagatatz/rescript-intellij-plugin/compare) ページで 2 タグ間を指定 |

新規バージョンを出す際は、本ドキュメントに追記する必要はない（`gradle.properties` が単一情報源）。ただし **バージョニング方針自体を変える場合は本ドキュメントを更新** すること。
