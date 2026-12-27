package com.rescript.plugin.wizard

import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.awt.Component
import java.awt.Container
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
}
