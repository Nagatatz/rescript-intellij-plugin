package com.rescript.plugin.settings

import com.intellij.ide.ui.search.SearchableOptionContributor
import com.intellij.ide.ui.search.SearchableOptionProcessor
import com.intellij.openapi.extensions.ExtensionPointName
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Checks that IDE discovery can find the page before any settings UI has been opened. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptSettingsSearchContributorTest {
    @Test
    fun `registered contributor maps search terms to the correct tabs`() {
        val extensions = ExtensionPointName.create<SearchableOptionContributor>("com.intellij.search.optionContributor")
        val contributor = extensions.extensionList.filterIsInstance<RescriptSettingsSearchContributor>().single()
        val options = mutableMapOf<String, String?>()
        contributor.processOptions(
            object : SearchableOptionProcessor() {
                override fun addOptions(
                    text: String,
                    path: String?,
                    hit: String?,
                    configurableId: String,
                    configurableDisplayName: String?,
                    applyStemming: Boolean,
                ) {
                    assertEquals("com.rescript.plugin.settings", configurableId)
                    assertEquals("ReScript", configurableDisplayName)
                    options[text] = path
                }
            },
        )
        assertEquals(RescriptSettingsSchema.entries.size, options.size)
        val expectedTabs =
            mapOf(
                "Project package roots" to "General",
                "Error Lens" to "Editor",
                "format check" to "Code Quality",
                "Runtime path" to "Advanced",
            )
        for ((query, expected) in expectedTabs) {
            assertEquals(expected, options.entries.first { it.key.contains(query) }.value, query)
        }
    }
}
