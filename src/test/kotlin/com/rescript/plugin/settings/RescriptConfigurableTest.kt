package com.rescript.plugin.settings

import com.intellij.openapi.project.Project
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.awt.Component
import java.awt.Container
import javax.swing.JCheckBox
import javax.swing.JLabel
import javax.swing.JSpinner

/** Checks the actual settings panel, including changes made through the reset lifecycle. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptConfigurableTest {
    private lateinit var project: Project

    private fun descendants(container: Container): List<Component> =
        container.components.flatMap { child ->
            if (child is Container) listOf(child) + descendants(child) else listOf(child)
        }

    @Test
    fun `section titles and dependent controls follow the schema without clearing preferences`() {
        val configurable = RescriptConfigurable(project)
        try {
            val controls = descendants(configurable.createComponent())
            configurable.reset()
            assertFalse(configurable.isModified())
            val labels = controls.filterIsInstance<JLabel>().map { it.text }
            for (section in RescriptSettingsSchema.entries.filterIsInstance<SchemaEntry.Section>()) {
                assertTrue(section.title in labels, section.title)
            }
            val byId = controls.associateBy { it.name }
            val dependencies =
                mapOf(
                    "incrementalTypecheckingAcrossFiles" to "incrementalTypecheckingEnabled",
                    "errorLensMinSeverity" to "errorLensEnabled",
                    "signatureHelpForConstructorPayloads" to "signatureHelpEnabled",
                    "inlayHintsMaxLength" to "inlayHintsEnabled",
                )
            for ((child, parent) in dependencies) {
                val checkbox = byId.getValue(parent) as JCheckBox
                checkbox.isSelected = true
                assertTrue(byId.getValue(child).isEnabled, child)
                checkbox.isSelected = false
                assertFalse(byId.getValue(child).isEnabled, child)
            }
            val hints = byId.getValue("inlayHintsEnabled") as JCheckBox
            val length = byId.getValue("inlayHintsMaxLength") as JSpinner
            hints.isSelected = true
            length.value = 75
            hints.isSelected = false
            assertEquals(75, length.value)
            assertTrue(configurable.isModified())
            configurable.reset()
            assertFalse(configurable.isModified())
            assertEquals(hints.isSelected, length.isEnabled)
            assertFalse(byId.getValue("removeUnusedOpensEnabled").isEnabled)
        } finally {
            configurable.disposeUIResources()
        }
    }
}
