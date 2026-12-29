package com.rescript.plugin.util

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import java.io.IOException

/**
 * Resolves the installed compiler from a source file's directory, including hoisted
 * installations. An unreadable local package must not inherit a parent's version.
 */
object RescriptCompilerVersion {
    private val manifestKey = Key.create<VirtualFile>("rescript.compiler.manifest")
    private val versionKey = Key.create<Pair<Long, String?>>("rescript.compiler.version")

    // Accept installed releases and prereleases, never dependency ranges or npm tags.
    private val semver =
        Regex("""(\d+)\.(\d+)\.(\d+)(?:-[\w-]+(?:\.[\w-]+)*)?(?:\+[\w-]+(?:\.[\w-]+)*)?""")

    /** Parses the numeric components of an installed version, including alpha builds. */
    fun parseSemver(version: String): Triple<Int, Int, Int>? {
        val parts = semver.matchEntire(version.trim())?.groupValues ?: return null
        return Triple(
            parts[1].toIntOrNull() ?: return null,
            parts[2].toIntOrNull() ?: return null,
            parts[3].toIntOrNull() ?: return null,
        )
    }

    /** Looks up the current package on a background thread. Only changed manifests are parsed. */
    fun installed(file: VirtualFile): String? {
        val manifest = nearest(file, RescriptPaths.RESCRIPT_PACKAGE_JSON)
        file.putUserData(manifestKey, manifest)
        if (manifest == null) return null
        val stamp = manifest.modificationStamp
        manifest.getUserData(versionKey)?.takeIf { it.first == stamp }?.let { return it.second }
        val version = readObject(manifest)?.let(::versionFrom)
        manifest.putUserData(versionKey, stamp to version)
        return version
    }

    /** Returns the last lookup for an EDT tooltip without resolving any paths or reading files. */
    fun cachedInstalled(file: VirtualFile): String? {
        val manifest = file.getUserData(manifestKey)?.takeIf { it.isValid } ?: return null
        return manifest.getUserData(versionKey)?.takeIf { it.first == manifest.modificationStamp }?.second
    }

    /** Unknown installations keep the existing ReScript 12 behavior. */
    fun isV13OrLater(file: VirtualFile): Boolean = (installed(file)?.let(::parseSemver)?.first ?: 0) >= 13

    /** Reads only a string version that can safely appear in a tooltip. */
    internal fun versionFrom(json: JsonObject): String? {
        val value = json.get("version") ?: return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) return null
        return value.asString.trim().takeIf { parseSemver(it) != null }
    }

    /**
     * @param file source file or folder where resolution starts
     * @param relativePath package or configuration path relative to each ancestor
     * @return nearest matching file, without crossing the parent traversal limit
     */
    internal fun nearest(
        file: VirtualFile,
        relativePath: String,
    ): VirtualFile? =
        generateSequence(if (file.isDirectory) file else file.parent) { it.parent }
            .take(RescriptSecurityUtils.MAX_PARENT_TRAVERSAL_DEPTH)
            .firstNotNullOfOrNull { it.findFileByRelativePath(relativePath) }

    /** Limits editor reads to small package manifests and project configurations. */
    internal fun readObject(file: VirtualFile): JsonObject? {
        if (file.isDirectory || file.length > MAX_JSON_BYTES) return null
        return try {
            val json = JsonParser.parseString(String(file.contentsToByteArray(), Charsets.UTF_8))
            if (json.isJsonObject) json.asJsonObject else null
        } catch (_: IOException) {
            null
        } catch (_: JsonParseException) {
            null
        }
    }

    private const val MAX_JSON_BYTES = 1024 * 1024
}
