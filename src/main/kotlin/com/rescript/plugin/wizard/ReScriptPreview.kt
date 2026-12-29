package com.rescript.plugin.wizard

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Opt-in compiler for new projects. Existing projects use their installed compiler. */
internal object ReScriptPreview {
    const val VERSION = "13.0.0-alpha.7"
    private val json = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /** Both the wizard and the generator enforce the same restrictions. */
    fun unavailableReason(
        template: ProjectTemplate,
        validation: ValidationLibrary,
        api: ApiStrategy,
    ): String? =
        when {
            template == ProjectTemplate.TAURI -> {
                "Tauri bindings require @rescript/core."
            }

            template == ProjectTemplate.RES_X -> {
                "rescript-bun uses the removed @taggedTemplate syntax."
            }

            template == ProjectTemplate.FULL_STACK && api == ApiStrategy.GRAPHQL -> {
                "Use REST for the preview. Relay is unverified."
            }

            template.supportsValidationSelection && validation == ValidationLibrary.SURY -> {
                "Sury requires ReScript 12. Select Zod to try 13."
            }

            else -> {
                null
            }
        }

    /** Update structured metadata in every workspace without rewriting sources or user text. */
    fun configure(
        files: Map<String, String>,
        manager: PackageManager,
    ): Map<String, String> =
        files.mapValues { (path, content) ->
            val name = path.substringAfterLast('/')
            if (name != "package.json" && name != "rescript.json") return@mapValues content
            val root = JsonParser.parseString(content).asJsonObject
            if (name == "package.json") {
                for (key in listOf("dependencies", "devDependencies")) {
                    val deps = root.getAsJsonObject(key) ?: continue
                    deps.remove("@rescript/core")
                    for (pkg in listOf("rescript", "@rescript/runtime")) {
                        if (deps.has(pkg)) deps.addProperty(pkg, VERSION)
                    }
                    // npm excludes prereleases from React's >=12 runtime peer range.
                    if (manager == PackageManager.NPM && deps.has("@rescript/react")) {
                        root.child("overrides").child("@rescript/react").addProperty("@rescript/runtime", VERSION)
                    }
                }
            } else {
                root.getAsJsonArray("dependencies")?.asList()?.removeIf {
                    it.isJsonPrimitive &&
                        it.asString == "@rescript/core"
                }
                root.getAsJsonArray("compiler-flags")?.asList()?.removeIf { it.asString == "-open RescriptCore" }
            }
            json.toJson(root)
        }

    private fun JsonObject.child(name: String): JsonObject =
        getAsJsonObject(name) ?: JsonObject().also { add(name, it) }
}
