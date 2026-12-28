# IntelliJ VCS Code Vision verification

This record covers [#208](https://github.com/Nagatatz/rescript-intellij-plugin/issues/208) and [#130](https://github.com/Nagatatz/rescript-intellij-plugin/issues/130). The test plugin is 0.1.19 with the descriptor and VCS registration tests in [#209](https://github.com/Nagatatz/rescript-intellij-plugin/pull/209). The diagnostic runs also vary the build script and workflow. Their temporary overrides are excluded from the release.

## Reproduction and cause

[OS Matrix](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52214220202) failed on macOS. Explicitly declaring the optional VCS dependency preserved registration but [did not resolve the macOS failure by itself](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52219082199). The failure was confined to IU-263.9005.84. The [platform changes for 2026.3](https://plugins.jetbrains.com/docs/intellij/api-changes-list-2026.html) describe how the VCS API moved into the bundled plugin `com.intellij.platform.vcs`. Both Linux and macOS distributions contained `com/intellij/codeInsight/hints/VcsCodeVisionLanguageContext.class` in `plugins/platform-vcs-plugin/lib/modules/intellij.platform.vcs.jar`. For 261 and 262 the class was under `lib/intellij.platform.vcs.jar`.

The Verifier's [IDE manager](https://github.com/JetBrains/intellij-plugin-verifier/blob/1.411/intellij-plugin-structure/structure-ide/src/main/java/com/jetbrains/plugin/structure/ide/ProductInfoBasedIdeManager.kt#L96-L102) accepts `Resources/product-info.json` on macOS. The class resolver in [1.405](https://github.com/JetBrains/intellij-plugin-verifier/blob/1.405/intellij-plugin-structure/structure-ide-classes/src/main/java/com/jetbrains/plugin/structure/ide/classes/resolver/ProductInfoClassResolver.kt#L237-L264) and [1.411](https://github.com/JetBrains/intellij-plugin-verifier/blob/1.411/intellij-plugin-structure/structure-ide-classes/src/main/java/com/jetbrains/plugin/structure/ide/classes/resolver/ProductInfoClassResolver.kt#L237-L264) checks for that file only at the IDE root. When this check fails, the [distribution resolver](https://github.com/JetBrains/intellij-plugin-verifier/blob/1.411/intellij-plugin-structure/structure-ide-classes/src/main/java/com/jetbrains/plugin/structure/ide/classes/DistributionIdeResolverProvider.kt#L46-L57) uses library JARs without the product layout.

## Verifier comparison

The [1.411 release](https://github.com/JetBrains/intellij-plugin-verifier/releases/tag/1.411) changes [dependency resolution for content modules](https://github.com/JetBrains/intellij-plugin-verifier/pull/1626). Its `dependencies.txt` distinguishes content modules and records the owning plugin. The CLI still accepts `check-plugin`, `-verification-reports-dir` and `-ignored-problems`. Both CLIs returned 1 for a missing command or incomplete `check-plugin` invocation. The new `-ignore-os-arch` option is unused. The Gradle task reads the same verdict and problem files in both runs. The ignored problems, failure levels and `recommended()` selection are unchanged.

The [first comparison](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52221301503) ran both CLIs sequentially per OS. The Windows PowerShell invocation split the old version argument and never ran 1.405, so its duplicate reports were discarded. The [Windows rerun](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52223775168) quoted the argument and moved the first report out of the output directory. The [minimum and build IDE check](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52224116139) checked one explicitly selected build at a time. SHA-256 was compared before and after each pair. Report comparisons include individual warning lines and their multiplicities.

The unmodified IDE layouts yielded the following results. Each cell lists compatibility problems, deprecated usages and experimental usages, in that order. The Ubuntu ZIP for both runs matched the PR build, SHA-256 `3b633fba728fbfa12267cfe0cfab6dd9deafd0e28865e1ac4833a90161e3e838`. The macOS ZIP had SHA-256 `fa5c5fe1718ec9ee7c35bcac6d819d643995b65ab8c99d14cd041a8106979724`.

| IDE | Ubuntu 1.405 | Ubuntu 1.411 | macOS 1.405 | macOS 1.411 |
| --- | --- | --- | --- | --- |
| IU-261.26222.65 (minimum) | 0 / 0 / 127 | 0 / 0 / 127 | untested | untested |
| IU-261.27258.209 | 0 / 0 / 127 | 0 / 0 / 127 | 0 / 0 / 127 | 0 / 0 / 127 |
| IU-262.10968.63 (build IDE) | 0 / 1 / 127 | 0 / 1 / 127 | untested | untested |
| IU-262.13339.17 | 0 / 1 / 127 | 0 / 1 / 127 | 0 / 1 / 127 | 0 / 1 / 127 |
| IU-263.9005.84 | 0 / 21 / 127 | 0 / 21 / 127 | 1 / 21 / 124 | 1 / 21 / 124 |

Both versions failed verification on the original macOS 263 layout. The unresolved interface and the missing experimental API warnings were related. The three warnings present on Ubuntu covered the interface itself and the `isAccepted` and `handleClick` overrides. Updating the Verifier alone left this problem in place.

## Decision and regression check

Use 1.411 for content-module reporting. For macOS installations with only `Resources/product-info.json`, Gradle exposes each top-level entry and the identical metadata file via symbolic links under `build/macVerifierIdes`. This leaves the installed IDE and plugin ZIP intact. The task clears previous links before recreating them. Every IDE selected by the platform plugin still reaches `verifyPlugin`. Layouts with a root descriptor pass through unchanged.

1. Compare the [macOS layout experiment](https://github.com/Nagatatz/rescript-intellij-plugin/actions/runs/52224662441) with the baseline, including ZIP hashes and individual warnings. Keep the exact run IDs and outcomes of the Windows rerun, macOS comparison and final three-OS gate in [#130](https://github.com/Nagatatz/rescript-intellij-plugin/issues/130) and [#209](https://github.com/Nagatatz/rescript-intellij-plugin/pull/209).
2. Run `./gradlew verifyPlugin` on macOS. For IU-263.9005.84, require a compatible verdict and all 127 experimental API warnings, including the three VCS references. Check the other recommended IDEs on Linux, macOS and Windows via OS Matrix Verify. Investigate any difference before merging.
3. On a future Verifier upgrade, try the unmodified macOS layout with the same ZIP and IDEs. Remove the adapter once the resolver reads the bundled metadata directly and the verdicts and usage reports agree.

The IDE fixture tests cover actual registration, accepted declarations and rejection of the file itself on the build IDE. The descriptor test checks optional loading. These checks do not exercise an IDE without VCS, visual rendering, a live Git history or other JetBrains products.
