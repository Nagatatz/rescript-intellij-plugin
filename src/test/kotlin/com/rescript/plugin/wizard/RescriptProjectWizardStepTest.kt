package com.rescript.plugin.wizard

import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.awt.Component
import java.awt.Container
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JList
import javax.swing.JTextArea

/** Exercises the template list as presented in the new project wizard. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptProjectWizardStepTest {
    private fun descendants(container: Container): List<Component> =
        container.components.flatMap { child ->
            if (child is Container) listOf(child) + descendants(child) else listOf(child)
        }

    @Test
    fun `categories appear once in first-seen order with all templates in declaration order`() {
        val step = RescriptProjectWizardStep(RescriptModuleBuilder())
        val list = descendants(step.component).filterIsInstance<JList<*>>().single()
        val rows = (0 until list.model.size).map { list.model.getElementAt(it) }
        val categories = ProjectTemplate.entries.map { it.category }.distinct()
        assertEquals(categories, rows.filterIsInstance<TemplateCategory>())
        var index = 0
        for (category in categories) {
            assertEquals(category, rows[index++])
            for (template in ProjectTemplate.entries.filter { it.category == category }) {
                assertEquals(template, rows[index++])
            }
        }
        assertEquals(rows.size, index)
    }

    @Test
    fun `initial description and navigation across headers track the selected template`() {
        val builder = RescriptModuleBuilder()
        val step = RescriptProjectWizardStep(builder)
        val controls = descendants(step.component)
        val list = controls.filterIsInstance<JList<*>>().single()
        val description = controls.filterIsInstance<JTextArea>().single()
        assertEquals(ProjectTemplate.BASIC, list.selectedValue)
        assertEquals(ProjectTemplate.BASIC.description, description.text)

        list.selectedIndex++
        assertEquals(ProjectTemplate.VITE_REACT, list.selectedValue)
        assertEquals(ProjectTemplate.VITE_REACT.description, description.text)
        step.updateDataModel()
        assertEquals(ProjectTemplate.VITE_REACT, builder.selectedTemplate)

        list.selectedIndex--
        assertEquals(ProjectTemplate.BASIC, list.selectedValue)
        list.selectedIndex--
        assertEquals(ProjectTemplate.BASIC, list.selectedValue)
        step.updateDataModel()
        assertEquals(ProjectTemplate.BASIC, builder.selectedTemplate)
    }

    @Test
    fun `switching package managers keeps the monorepo preview selected and updates the builder`() {
        val builder = RescriptModuleBuilder()
        val step = RescriptProjectWizardStep(builder)
        val controls = descendants(step.component)
        val list = controls.filterIsInstance<JList<*>>().single()
        val manager = controls.filterIsInstance<JComboBox<*>>().single { it.selectedItem is PackageManager }
        val preview = controls.filterIsInstance<JCheckBox>().single()
        list.setSelectedValue(ProjectTemplate.MONOREPO, true)
        preview.doClick()
        for (selected in listOf(PackageManager.NPM, PackageManager.PNPM)) {
            manager.selectedItem = selected
            step.updateDataModel()
            assertEquals(ProjectTemplate.MONOREPO, builder.selectedTemplate)
            assertEquals(selected, builder.packageManager)
            assertEquals(true, builder.usePreview)
        }
    }

    @Test
    fun `preview is opt in and switching to an incompatible template clears the selection`() {
        val builder = RescriptModuleBuilder()
        val step = RescriptProjectWizardStep(builder)
        val controls = descendants(step.component)
        val list = controls.filterIsInstance<JList<*>>().single()
        val preview = controls.filterIsInstance<JCheckBox>().single()
        val api = controls.filterIsInstance<JComboBox<*>>().single { it.selectedItem is ApiStrategy }
        assertEquals(false, preview.isSelected)
        assertEquals(false, api.isVisible)
        preview.doClick()
        step.updateDataModel()
        assertEquals(true, builder.usePreview)
        list.setSelectedValue(ProjectTemplate.TAURI, true)
        step.updateDataModel()
        assertEquals(false, builder.usePreview)
        assertEquals(false, preview.isEnabled)
        list.setSelectedValue(ProjectTemplate.FULL_STACK, true)
        assertEquals(true, api.isVisible)
        assertEquals(true, preview.isEnabled)
        assertEquals(false, preview.isSelected)
        api.selectedItem = ApiStrategy.GRAPHQL
        assertEquals(false, preview.isEnabled)
    }
}
