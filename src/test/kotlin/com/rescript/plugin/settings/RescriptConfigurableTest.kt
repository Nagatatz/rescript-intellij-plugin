package com.rescript.plugin.settings

import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.awt.Component
import java.awt.Container
import java.nio.file.Path
import javax.swing.JCheckBox
import javax.swing.JSpinner
import javax.swing.JTabbedPane

/** Checks the actual settings panel, including changes made through the reset lifecycle. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptConfigurableTest {
    private lateinit var project: Project

    private fun descendants(container: Container): List<Component> =
        container.components.flatMap { child ->
            if (child is Container) listOf(child) + descendants(child) else listOf(child)
        }

    @Test
    fun `tabs and dependent controls follow the schema without clearing preferences`() {
        val configurable = RescriptConfigurable(project)
        try {
            val tabs = configurable.createComponent() as JTabbedPane
            val controls = descendants(tabs)
            configurable.reset()
            assertFalse(configurable.isModified())
            val sections = RescriptSettingsSchema.entries.filterIsInstance<SchemaEntry.Section>()
            assertEquals(sections.map { it.title }, (0 until tabs.tabCount).map { tabs.getTitleAt(it) })
            assertEquals(0, tabs.selectedIndex)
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

    @Test
    fun `settings search reveals each tab without discarding pending edits`() {
        val configurable = RescriptConfigurable(project)
        try {
            val tabs = configurable.createComponent() as JTabbedPane
            configurable.reset()
            val node = descendants(tabs).single { it.name == "nodePath" } as TextFieldWithBrowseButton
            node.text = "custom-node"
            val searches =
                mapOf(
                    "Error Lens" to "Editor",
                    " FORMAT CHECK " to "Code Quality",
                    "runtime path" to "Advanced",
                    "project package roots" to "General",
                    "Advanced" to "Advanced",
                )
            for ((query, title) in searches) {
                configurable.enableSearch(query)?.run()
                assertEquals(title, tabs.getTitleAt(tabs.selectedIndex), query)
            }
            assertEquals("custom-node", node.text)
            assertTrue(configurable.isModified())
        } finally {
            configurable.disposeUIResources()
        }
    }

    @Test
    fun `invalid paths reveal their tab before applying any edits`(
        @TempDir tempDir: Path,
    ) {
        val configurable = RescriptConfigurable(project)
        try {
            val tabs = configurable.createComponent() as JTabbedPane
            configurable.reset()
            val controls = descendants(tabs).associateBy { it.name }
            val settings = RescriptProjectSettings.getInstance(project)
            val initial = settings.inlayHintsEnabled
            (controls.getValue("inlayHintsEnabled") as JCheckBox).isSelected = !initial
            val binary = controls.getValue("rescriptBinaryPath") as TextFieldWithBrowseButton
            binary.text = tempDir.resolve("missing").toString()
            assertThrows(ConfigurationException::class.java) { configurable.apply() }
            assertEquals("Advanced", tabs.getTitleAt(tabs.selectedIndex))
            val node = controls.getValue("nodePath") as TextFieldWithBrowseButton
            node.text = tempDir.resolve("missing-node").toString()
            assertThrows(ConfigurationException::class.java) { configurable.apply() }
            assertEquals("General", tabs.getTitleAt(tabs.selectedIndex))
            assertEquals(initial, settings.inlayHintsEnabled)
        } finally {
            configurable.disposeUIResources()
        }
    }
}
