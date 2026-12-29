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
    ): Map<String, String> {
        val manifests = setOf("package.json", "rescript.json")
        val metadata =
            files
                .filterKeys { it.substringAfterLast('/') in manifests }
                .mapValues { JsonParser.parseString(it.value).asJsonObject }
        for ((path, root) in metadata) {
            if (path.substringAfterLast('/') == "package.json") {
                for (key in listOf("dependencies", "devDependencies")) {
                    val deps = root.getAsJsonObject(key) ?: continue
                    deps.remove("@rescript/core")
                    for (pkg in listOf("rescript", "@rescript/runtime")) {
                        if (deps.has(pkg)) deps.addProperty(pkg, VERSION)
                    }
                    // npm excludes prereleases from React's >=12 peer range and reads overrides only at the root.
                    if (manager == PackageManager.NPM && deps.has("@rescript/react")) {
                        metadata
                            .getValue("package.json")
                            .child("overrides")
                            .child("@rescript/react")
                            .addProperty("@rescript/runtime", VERSION)
                    }
                }
            } else {
                root.getAsJsonArray("dependencies")?.asList()?.removeIf {
                    it.isJsonPrimitive &&
                        it.asString == "@rescript/core"
                }
                root.getAsJsonArray("compiler-flags")?.asList()?.removeIf { it.asString == "-open RescriptCore" }
            }
        }
        return files.mapValues { (path, content) -> metadata[path]?.let { json.toJson(it) } ?: content }
    }

    private fun JsonObject.child(name: String): JsonObject =
        getAsJsonObject(name) ?: JsonObject().also { add(name, it) }
}
