package com.rescript.plugin.wizard.templates

import com.rescript.plugin.wizard.PackageManager
import com.rescript.plugin.wizard.ValidationLibrary
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ViteReactTemplateFilesTest {
    private val ctx = TemplateContext("demo", PackageManager.PNPM)

    @Test
    fun `vite config imports defineConfig from vite-plus`() {
        val cfg = ViteReactTemplateFiles.generate(ctx)["vite.config.mjs"]!!
        assertTrue(cfg.contains("from \"vite-plus\""))
        assertTrue(cfg.contains("react()"))
    }

    @Test
    fun `package json declares vite-plus dependencies`() {
        val pkg = ViteReactTemplateFiles.generate(ctx)["package.json"]!!
        assertTrue(pkg.contains("\"vite-plus\""))
        assertTrue(pkg.contains("\"@voidzero-dev/vite-plus-core\""))
        assertTrue(pkg.contains("\"vitest\""))
    }

    @Test
    fun `npm scripts use vp dev, vp build, vp test`() {
        val pkg = ViteReactTemplateFiles.generate(ctx)["package.json"]!!
        assertTrue(pkg.contains("\"dev\": \"vp dev\""))
        assertTrue(pkg.contains("\"build\": \"vp build\""))
        assertTrue(pkg.contains("\"test\": \"vp test\""))
    }

    @Test
    fun `template includes README, gitignore, editorconfig, CI, and a vitest sample`() {
        val files = ViteReactTemplateFiles.generate(ctx)
        assertTrue(files.containsKey("README.md"))
        assertTrue(files.containsKey(".gitignore"))
        assertTrue(files.containsKey(".editorconfig"))
        assertTrue(files.containsKey(".github/workflows/ci.yml"))
        assertTrue(files.containsKey("src/__tests__/App.test.mjs"))
    }

    @Test
    fun `README explains the Vite Plus core alias and the plain Vite fallback`() {
        val readme = ViteReactTemplateFiles.generate(ctx)["README.md"]!!
        assertTrue(readme.contains("Vite+"))
        assertTrue(readme.contains("@voidzero-dev/vite-plus-core"))
        assertTrue(readme.contains("fall back to classic Vite"))
    }

    @Test
    fun `vite resolves to the Vite Plus core build through an npm alias`() {
        // Vite+ 1.x aborts `vp build` unless `vite` is its own core package.
        val pkg = ViteReactTemplateFiles.generate(ctx)["package.json"]!!
        assertTrue(pkg.contains("\"vite\": \"npm:@voidzero-dev/vite-plus-core@${TemplateVersions.VITE_PLUS_CORE}\""))
    }

    @Test
    fun `rescript json enables JSX v4 and depends on rescript-react`() {
        val rj = ViteReactTemplateFiles.generate(ctx)["rescript.json"]!!
        assertTrue(rj.contains("\"jsx\""))
        assertTrue(rj.contains("@rescript/react"))
    }

    @Test
    fun `App demonstrates useState + form + fetch`() {
        val files = ViteReactTemplateFiles.generate(ctx)
        val app = files["src/App.res"]!!
        assertTrue(files.containsKey("src/Api.res"))
        assertTrue(app.contains("React.useState"))
        assertTrue(app.contains("onSubmit"))
        assertTrue(app.contains("Api.greet"))
        assertTrue(files["src/Api.res"]!!.contains("fetch"))
        assertTrue(files["src/Api.res"]!!.contains("/api/greet"))
    }

    @Test
    fun `ships nvmrc, LICENSE, and dependabot config`() {
        val files = ViteReactTemplateFiles.generate(ctx)
        assertTrue(files.containsKey(".nvmrc"))
        assertTrue(files.containsKey("LICENSE"))
        assertTrue(files.containsKey(".github/dependabot.yml"))
        assertTrue(files[".nvmrc"]!!.contains(TemplateVersions.NODE_MAJOR))
        assertTrue(files["LICENSE"]!!.contains("MIT License"))
        assertTrue(files["LICENSE"]!!.contains("demo"))
        assertTrue(files[".github/dependabot.yml"]!!.contains("package-ecosystem: \"npm\""))
    }

    @Test
    fun `package json declares test coverage script and provider`() {
        val pkg = ViteReactTemplateFiles.generate(ctx)["package.json"]!!
        assertTrue(pkg.contains("\"test:coverage\""))
        assertTrue(pkg.contains("\"@vitest/coverage-v8\""))
    }

    @Test
    fun `zod variant ships Validation res and pins the zod dependency`() {
        val zodCtx = ctx.copy(validationLibrary = ValidationLibrary.ZOD)
        val files = ViteReactTemplateFiles.generate(zodCtx)
        assertTrue(files["src/Validation.res"]!!.contains("@module(\"zod\")"))
        assertTrue(files["src/Validation.res"]!!.contains("parseGreetForm"))
        val pkg = files["package.json"]!!
        assertTrue(pkg.contains("\"zod\""))
        assertFalse(pkg.contains("\"sury\""))
    }

    @Test
    fun `sury variant ships Validation res and pins the sury dependency`() {
        val suryCtx = ctx.copy(validationLibrary = ValidationLibrary.SURY)
        val files = ViteReactTemplateFiles.generate(suryCtx)
        assertTrue(files["src/Validation.res"]!!.contains("S.parseAsResult(~to=greetFormSchema)"))
        assertTrue(files["src/Validation.res"]!!.contains("parseGreetForm"))
        val pkg = files["package.json"]!!
        assertTrue(pkg.contains("\"sury\": \"^11.1.0\""))
        assertFalse(pkg.contains("\"zod\""))
    }

    @Test
    fun `published Vite Plus tuple resolves the same core and Vitest for both validation variants`() {
        // An independent oracle: npm view vite-plus@1.12.0 dependencies --json.
        val expected =
            mapOf(
                "vite-plus" to "1.12.0",
                "vite" to "npm:@voidzero-dev/vite-plus-core@8.4.5000",
                "@voidzero-dev/vite-plus-core" to "8.4.5000",
                "vitest" to "5.1.2",
                "@vitest/coverage-v8" to "5.1.2",
            )
        for (manager in PackageManager.entries) {
            for (validation in listOf(ValidationLibrary.ZOD, ValidationLibrary.SURY)) {
                val pkg =
                    ViteReactTemplateFiles.generate(
                        ctx.copy(packageManager = manager, validationLibrary = validation),
                    )["package.json"]!!
                for ((name, version) in expected) {
                    assertTrue(
                        pkg.contains("\"$name\": \"$version\""),
                        "Expected $name=$version for $manager and $validation",
                    )
                }
            }
        }
    }

    @Test
    fun `App res validates form input through Validation parseGreetForm`() {
        val app = ViteReactTemplateFiles.generate(ctx)["src/App.res"]!!
        assertTrue(app.contains("Validation.parseGreetForm"))
    }
}
