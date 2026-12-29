package com.rescript.plugin.wizard

import com.google.gson.JsonParser
import com.rescript.plugin.wizard.templates.TemplateContext
import com.rescript.plugin.wizard.templates.TemplateVersions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ReScriptPreviewTest {
    private val stable = TemplateContext("app", PackageManager.PNPM)
    private val preview = stable.copy(usePreview = true)

    @Test
    fun `each supported project pins both packages and preserves the stable sources`() {
        for (template in ProjectTemplate.entries - setOf(ProjectTemplate.TAURI, ProjectTemplate.RES_X)) {
            val before = template.generateFiles(stable)
            val after = RescriptProjectGenerator.generateFiles(template, preview)
            assertEquals(before.keys, after.keys)
            var compilers = 0
            for ((path, content) in after) {
                when (path.substringAfterLast('/')) {
                    "package.json" -> {
                        val root = JsonParser.parseString(content).asJsonObject
                        val deps = root.getAsJsonObject("dependencies") ?: continue
                        assertFalse(deps.has("@rescript/core"))
                        if (!deps.has("rescript")) continue
                        compilers++
                        assertEquals(ReScriptPreview.VERSION, deps["rescript"].asString)
                        assertEquals(ReScriptPreview.VERSION, deps["@rescript/runtime"].asString)
                        assertFalse(root.has("overrides"))
                        val original = JsonParser.parseString(before.getValue(path)).asJsonObject
                        assertEquals(
                            TemplateVersions.RESCRIPT,
                            original.getAsJsonObject("dependencies")["rescript"].asString,
                        )
                    }

                    "rescript.json" -> {
                        assertFalse(content.contains("@rescript/core"))
                        assertFalse(content.contains("-open RescriptCore"))
                    }

                    else -> {
                        assertEquals(before[path], content, path)
                    }
                }
            }
            assertEquals(if (template == ProjectTemplate.MONOREPO) 3 else 1, compilers, template.name)
        }
    }

    @Test
    fun `only npm React projects need the prerelease peer override`() {
        val npm = preview.copy(packageManager = PackageManager.NPM)
        val react = ProjectTemplate.VITE_REACT.generateFiles(npm).getValue("package.json")
        val overrides = JsonParser.parseString(react).asJsonObject.getAsJsonObject("overrides")
        assertEquals(
            ReScriptPreview.VERSION,
            overrides.getAsJsonObject("@rescript/react")["@rescript/runtime"].asString,
        )
        assertFalse(
            ProjectTemplate.BASIC
                .generateFiles(npm)
                .getValue("package.json")
                .contains("overrides"),
        )
    }

    @Test
    fun `Astro preview preserves the existing npm override when adding the React runtime override`() {
        val files = ProjectTemplate.ASTRO.generateFiles(preview.copy(packageManager = PackageManager.NPM))
        val overrides = JsonParser.parseString(files.getValue("package.json")).asJsonObject.getAsJsonObject("overrides")
        assertEquals(TemplateVersions.ASTRO_DOMUTILS, overrides["domutils"].asString)
        assertEquals(
            ReScriptPreview.VERSION,
            overrides.getAsJsonObject("@rescript/react")["@rescript/runtime"].asString,
        )
    }

    @Test
    fun `unsupported configurations never silently generate a broken preview`() {
        for (template in listOf(ProjectTemplate.TAURI, ProjectTemplate.RES_X)) {
            assertThrows(IllegalArgumentException::class.java) { template.generateFiles(preview) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectTemplate.BASIC.generateFiles(preview.copy(validationLibrary = ValidationLibrary.SURY))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectTemplate.FULL_STACK.generateFiles(preview.copy(apiStrategy = ApiStrategy.GRAPHQL))
        }
    }
}
