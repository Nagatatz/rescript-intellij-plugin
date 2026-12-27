package com.rescript.plugin.wizard.templates

import com.rescript.plugin.wizard.PackageManager
import com.rescript.plugin.wizard.ProjectTemplate
import com.rescript.plugin.wizard.ValidationLibrary
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks the resolved template manifests, including version pairs with upstream constraints. */
class TemplateDependencyVersionsTest {
    @Test
    fun `Vite Plus templates use its published core alias and test runner`() {
        // From vite-plus@1.12.0 dependencies. Its core has an independent release number.
        val expected =
            mapOf(
                "vite-plus" to "1.12.0",
                "vite" to "npm:@voidzero-dev/vite-plus-core@8.4.5000",
                "@voidzero-dev/vite-plus-core" to "8.4.5000",
            )
        val templates =
            listOf(
                ProjectTemplate.VITE_REACT,
                ProjectTemplate.ELECTRON,
                ProjectTemplate.TAURI,
                ProjectTemplate.HONO_INERTIA,
                ProjectTemplate.FULL_STACK,
                ProjectTemplate.MONOREPO,
            )
        for (template in templates) {
            val manifest = if (template == ProjectTemplate.MONOREPO) "packages/client/package.json" else "package.json"
            for (library in ValidationLibrary.entries) {
                val ctx = TemplateContext("demo", PackageManager.PNPM, library)
                val pkg = template.generateFiles(ctx).getValue(manifest)
                for ((name, version) in expected) {
                    assertTrue(pkg.contains("\"$name\": \"$version\""), "$template / $library requires $name@$version")
                }
                if (template != ProjectTemplate.HONO_INERTIA) {
                    assertTrue(pkg.contains("\"vitest\": \"5.1.2\""))
                    assertTrue(pkg.contains("\"@vitest/coverage-v8\": \"5.1.2\""))
                }
            }
        }
    }

    @Test
    fun `Expo follows bundledNativeModules while the bare template aligns Metro with React Native`() {
        val expo = ProjectTemplate.REACT_NATIVE.generateFiles("demo").getValue("package.json")
        assertTrue(expo.contains("\"expo\": \"^58.1.5\""))
        assertTrue(expo.contains("\"react-native\": \"0.88.2\""))
        val bare = ProjectTemplate.REACT_NATIVE_CLI.generateFiles("demo").getValue("package.json")
        val packages =
            listOf(
                "react-native",
                "@react-native/babel-preset",
                "@react-native/metro-config",
                "@react-native/typescript-config",
            )
        for (name in packages) {
            assertTrue(bare.contains("\"$name\": \"^0.89.1\""), "Unexpected $name in bare template")
        }
    }

    /**
     * Extracts a semver version string for a given package from a package.json string.
     *
     * @param packageJson the raw package.json content
     * @param packageName the npm package name to look up
     * @return the version range string (e.g., "^19.0.4"), or null if not found
     */
    private fun extractVersion(
        packageJson: String,
        packageName: String,
    ): String? {
        // Match "packageName": "^x.y.z" or "~x.y.z" — only semver ranges, not script values
        val regex = Regex(""""${Regex.escape(packageName)}"\s*:\s*"([~^]?\d+\.\d+\.\d+)"""")
        return regex.find(packageJson)?.groupValues?.get(1)
    }

    /**
     * Asserts that a version range string has a minimum version at or above the expected floor.
     *
     * Parses caret ranges like "^19.0.4" and verifies the base version meets the minimum.
     *
     * @param packageName used only for assertion messages
     * @param versionRange the version range string (e.g., "^19.0.4")
     * @param minMajor minimum expected major version
     * @param minMinor minimum expected minor version
     * @param minPatch minimum expected patch version
     */
    private fun assertMinVersion(
        packageName: String,
        versionRange: String?,
        minMajor: Int,
        minMinor: Int,
        minPatch: Int,
    ) {
        assertTrue(versionRange != null, "$packageName should be present")
        val cleaned = versionRange!!.removePrefix("^").removePrefix("~")
        val parts = cleaned.split(".").map { it.toInt() }
        val major = parts[0]
        val minor = parts.getOrElse(1) { 0 }
        val patch = parts.getOrElse(2) { 0 }
        val actual = major * 1_000_000 + minor * 1_000 + patch
        val expected = minMajor * 1_000_000 + minMinor * 1_000 + minPatch
        assertTrue(
            actual >= expected,
            "$packageName version $versionRange should be >= $minMajor.$minMinor.$minPatch",
        )
    }

    @Test
    fun `ViteReact has secure dependency versions`() {
        val files = ProjectTemplate.VITE_REACT.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("react", extractVersion(pkg, "react"), 19, 0, 4)
        assertMinVersion("react-dom", extractVersion(pkg, "react-dom"), 19, 0, 4)
        assertMinVersion("@vitejs/plugin-react", extractVersion(pkg, "@vitejs/plugin-react"), 6, 0, 0)
        // 1.1.0 is the first vite-plus line without the tinypool advisories
        // (GHSA-5gmw-xhrv-c9v3 / GHSA-85c8-ppgw-ccpr) inherited from oxfmt.
        assertMinVersion("vite-plus", extractVersion(pkg, "vite-plus"), 1, 1, 0)
    }

    @Test
    fun `Nextjs has secure dependency versions`() {
        val files = ProjectTemplate.NEXTJS.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("react", extractVersion(pkg, "react"), 19, 0, 4)
        assertMinVersion("react-dom", extractVersion(pkg, "react-dom"), 19, 0, 4)
        assertMinVersion("next", extractVersion(pkg, "next"), 16, 0, 0)
    }

    @Test
    fun `Electron has secure dependency versions`() {
        val files = ProjectTemplate.ELECTRON.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("react", extractVersion(pkg, "react"), 19, 0, 4)
        assertMinVersion("react-dom", extractVersion(pkg, "react-dom"), 19, 0, 4)
        assertMinVersion("@vitejs/plugin-react", extractVersion(pkg, "@vitejs/plugin-react"), 6, 0, 0)
        assertMinVersion("electron", extractVersion(pkg, "electron"), 40, 0, 0)
        assertTrue(extractVersion(pkg, "vite-plus") != null, "vite-plus should be present")
    }

    @Test
    fun `Tauri has secure dependency versions`() {
        val files = ProjectTemplate.TAURI.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("react", extractVersion(pkg, "react"), 19, 0, 4)
        assertMinVersion("react-dom", extractVersion(pkg, "react-dom"), 19, 0, 4)
        assertMinVersion("@tauri-apps/api", extractVersion(pkg, "@tauri-apps/api"), 2, 0, 0)
        assertMinVersion("@tauri-apps/cli", extractVersion(pkg, "@tauri-apps/cli"), 2, 0, 0)
        // @rescript-tauri/core is a 0.x package; assert presence rather than a minimum floor.
        assertTrue(
            extractVersion(pkg, "@rescript-tauri/core") != null,
            "@rescript-tauri/core should be present",
        )
        assertTrue(extractVersion(pkg, "vite-plus") != null, "vite-plus should be present")
    }

    @Test
    fun `ReactNative has secure dependency versions`() {
        val files = ProjectTemplate.REACT_NATIVE.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("react", extractVersion(pkg, "react"), 19, 0, 4)
        assertMinVersion("react-native", extractVersion(pkg, "react-native"), 0, 84, 0)
        assertMinVersion("expo", extractVersion(pkg, "expo"), 55, 0, 0)
    }

    @Test
    fun `CloudflareWorkers has secure dependency versions`() {
        val files = ProjectTemplate.CLOUDFLARE_WORKERS.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("wrangler", extractVersion(pkg, "wrangler"), 4, 0, 0)
    }

    @Test
    fun `AwsLambda has secure dependency versions`() {
        val files = ProjectTemplate.AWS_LAMBDA.generateFiles("test")
        val pkg = files["package.json"]!!
        assertMinVersion("esbuild", extractVersion(pkg, "esbuild"), 0, 27, 0)
    }

    @Test
    fun `Monorepo has secure dependency versions`() {
        val files = ProjectTemplate.MONOREPO.generateFiles("test")
        val rootPkg = files["package.json"]!!
        assertMinVersion("concurrently", extractVersion(rootPkg, "concurrently"), 9, 0, 0)
        val clientPkg = files["packages/client/package.json"]!!
        assertMinVersion("react", extractVersion(clientPkg, "react"), 19, 0, 4)
        assertMinVersion("react-dom", extractVersion(clientPkg, "react-dom"), 19, 0, 4)
        assertMinVersion("@vitejs/plugin-react", extractVersion(clientPkg, "@vitejs/plugin-react"), 6, 0, 0)
        assertTrue(extractVersion(clientPkg, "vite-plus") != null, "client should depend on vite-plus")
    }
}
