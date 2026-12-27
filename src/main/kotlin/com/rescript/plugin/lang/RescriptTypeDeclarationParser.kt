package com.rescript.plugin.lang

import com.rescript.plugin.util.RescriptRegexPatterns

/** A single constructor arm in a variant type declaration. */
data class VariantConstructor(
    val name: String,
    val payload: String?,
)

/** A single field in a record type declaration. */
data class RecordField(
    val name: String,
    val typeAnnotation: String,
    val isMutable: Boolean,
)

/** Sealed hierarchy representing the parsed shape of a ReScript type declaration. */
sealed class TypeShape {
    /** A variant type with one or more constructors. */
    data class Variant(
        val constructors: List<VariantConstructor>,
    ) : TypeShape()

    /** A record type with named fields. */
    data class Record(
        val fields: List<RecordField>,
    ) : TypeShape()

    /** Fallback for type declarations that could not be parsed as variant or record. */
    data object Unknown : TypeShape()
}

/**
 * Text-based parser for ReScript type declarations.
 *
 * Extracts the shape (variant or record) from the raw text of a `type` declaration.
 * Used by code generation actions to produce switch arms or module type signatures
 * from existing type definitions.
 *
 * @see RescriptGenerateSwitchAction
 */
object RescriptTypeDeclarationParser {
    /** Pattern matching `type <name>` at the start of a declaration. */
    private val TYPE_NAME_PATTERN = Regex("""^\s*type\s+(${RescriptRegexPatterns.LOWER_NAME})""")

    /** Pattern matching a variant constructor: `Name` or `Name(payload)`. */
    private val CONSTRUCTOR_PATTERN = RescriptRegexPatterns.CONSTRUCTOR_WITH_PAYLOAD

    /** Pattern matching a record field: `mutable? name: type`. */
    private val RECORD_FIELD_PATTERN = Regex("""^(mutable\s+)?(${RescriptRegexPatterns.LOWER_NAME})\s*:\s*(.+)$""")

    /**
     * Parses a ReScript type declaration text into a [TypeShape].
     *
     * @param declarationText the raw text of the type declaration (e.g., `type color = Red | Green | Blue`)
     * @return the parsed shape (Variant, Record, or Unknown)
     */
    fun parse(declarationText: String): TypeShape {
        val body = extractBody(declarationText) ?: return TypeShape.Unknown
        val trimmed = body.trim()

        if (trimmed.isEmpty()) return TypeShape.Unknown

        // Record: starts with {
        if (trimmed.startsWith("{")) {
            return parseRecord(trimmed)
        }

        // Variant: contains | or starts with uppercase letter
        if (trimmed.contains("|") || trimmed.first().isUpperCase()) {
            return parseVariant(trimmed)
        }

        return TypeShape.Unknown
    }

    /**
     * Extracts the type name from a declaration text.
     *
     * @param declarationText the raw text (e.g., `type color = Red | Blue`)
     * @return the type name (e.g., `"color"`), or null if not found
     */
    fun extractTypeName(declarationText: String): String? {
        val match = TYPE_NAME_PATTERN.find(declarationText)
        return match?.groupValues?.get(1)
    }

    private fun extractBody(text: String): String? {
        val eqIndex = text.indexOf('=')
        if (eqIndex < 0) return null
        return text.substring(eqIndex + 1)
    }

    private fun parseVariant(text: String): TypeShape {
        val constructors = mutableListOf<VariantConstructor>()

        // Split by | and process each arm
        val arms =
            text.split("|").map { it.trim() }.filter { it.isNotEmpty() }

        for (arm in arms) {
            val constructor = parseConstructor(arm)
            if (constructor != null) {
                constructors.add(constructor)
            }
        }

        return if (constructors.isNotEmpty()) {
            TypeShape.Variant(constructors)
        } else {
            TypeShape.Unknown
        }
    }

    private fun parseConstructor(arm: String): VariantConstructor? {
        val trimmed = arm.trim()
        if (trimmed.isEmpty()) return null

        // Match: ConstructorName or ConstructorName(payload)
        val match = CONSTRUCTOR_PATTERN.find(trimmed)
        return if (match != null) {
            VariantConstructor(
                name = match.groupValues[1],
                payload = match.groupValues[2].ifEmpty { null },
            )
        } else {
            null
        }
    }

    private fun parseRecord(text: String): TypeShape {
        // Remove outer braces
        val inner =
            text.trimStart('{').trimEnd('}').trim()
        if (inner.isEmpty()) return TypeShape.Record(emptyList())

        val fields = mutableListOf<RecordField>()

        // Split by comma, handling potential newlines
        val parts = inner.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }

        for (part in parts) {
            val field = parseField(part)
            if (field != null) {
                fields.add(field)
            }
        }

        return TypeShape.Record(fields)
    }

    private fun parseField(text: String): RecordField? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        // Match: mutable? fieldName: type
        val match = RECORD_FIELD_PATTERN.find(trimmed)
        return if (match != null) {
            RecordField(
                name = match.groupValues[2],
                typeAnnotation = match.groupValues[3].trim(),
                isMutable = match.groupValues[1].isNotEmpty(),
            )
        } else {
            null
        }
    }
}
