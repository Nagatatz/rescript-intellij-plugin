package com.rescript.plugin.wizard

import com.intellij.ide.util.projectWizard.ModuleWizardStep
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JTextArea
import javax.swing.ListSelectionModel
import javax.swing.border.EmptyBorder

/**
 * Wizard step UI for configuring a new ReScript project.
 *
 * Provides a template selection list grouped by [TemplateCategory],
 * a description panel showing details about the selected template,
 * a package manager combo box, and a validation library combo box.
 * The validation combo is hidden when the selected template opts out via
 * [ProjectTemplate.supportsValidationSelection]. Values are written back to
 * [RescriptModuleBuilder] via [updateDataModel].
 */
class RescriptProjectWizardStep(
    private val builder: RescriptModuleBuilder,
) : ModuleWizardStep() {
    private val packageManagerCombo =
        JComboBox(PackageManager.entries.toTypedArray()).apply {
            selectedItem = PackageManager.PNPM
        }
    private val preview = JCheckBox("Use ReScript ${ReScriptPreview.VERSION} (preview)", builder.usePreview)
    private val previewHint = JLabel()
    private val apiLabel = JLabel("API strategy:")
    private val apiStrategyCombo =
        JComboBox(ApiStrategy.entries.toTypedArray()).apply {
            selectedItem = ApiStrategy.REST
            toolTipText =
                "API shape for full-stack templates. REST uses Hono routes + fetch; " +
                "GraphQL mounts graphql-yoga on Hono and wires rescript-relay on the client. " +
                "Currently only affects the FULL_STACK template."
        }
    private val validationLibraryCombo =
        JComboBox(ValidationLibrary.entries.toTypedArray()).apply {
            selectedItem = ValidationLibrary.ZOD
            toolTipText =
                "HTTP input validation library used by server templates. " +
                "zod is TS-first; sury is ReScript-native."
        }
    private val validationLibraryLabel = JLabel("Validation library:")
    private val databaseCombo =
        JComboBox(Database.entries.toTypedArray()).apply {
            selectedItem = Database.LIBSQL
            toolTipText =
                "Database backend wired into server templates. libSQL/SQLite uses a " +
                "local file; PostgreSQL and MySQL also produce a compose.yaml so " +
                "`docker compose up` brings the database up locally."
        }
    private val databaseLabel = JLabel("Database:")
    private val templateListModel = DefaultListModel<Any>()
    private val templateList = JBList(templateListModel)
    private val descriptionArea =
        JTextArea().apply {
            isEditable = false
            lineWrap = true
            wrapStyleWord = true
            border = EmptyBorder(8, 8, 8, 8)
        }

    init {
        populateTemplateList()
        configureTemplateList()
        apiStrategyCombo.addActionListener { refreshPreview() }
        validationLibraryCombo.addActionListener { refreshPreview() }
        preview.addActionListener { refreshPreview() }
    }

    override fun getComponent(): JComponent {
        val panel = JPanel(BorderLayout())
        val innerPanel = JPanel(GridBagLayout())
        val gbc =
            GridBagConstraints().apply {
                fill = GridBagConstraints.BOTH
                insets = Insets(5, 5, 5, 5)
                anchor = GridBagConstraints.NORTHWEST
            }

        // Template label
        gbc.gridx = 0
        gbc.gridy = 0
        gbc.gridwidth = 2
        gbc.weightx = 1.0
        gbc.weighty = 0.0
        innerPanel.add(JLabel("Project template:"), gbc)

        // Template list (left)
        gbc.gridy = 1
        gbc.gridwidth = 1
        gbc.weightx = 0.5
        gbc.weighty = 1.0
        val listScroll =
            JBScrollPane(templateList).apply {
                preferredSize = Dimension(250, 300)
            }
        innerPanel.add(listScroll, gbc)

        // Description panel (right)
        gbc.gridx = 1
        gbc.weightx = 0.5
        val descScroll =
            JBScrollPane(descriptionArea).apply {
                preferredSize = Dimension(250, 300)
            }
        innerPanel.add(descScroll, gbc)

        // Package manager
        gbc.gridx = 0
        gbc.gridy = 2
        gbc.gridwidth = 1
        gbc.weightx = 0.0
        gbc.weighty = 0.0
        gbc.fill = GridBagConstraints.NONE
        innerPanel.add(JLabel("Package manager:"), gbc)

        gbc.gridx = 1
        gbc.fill = GridBagConstraints.HORIZONTAL
        innerPanel.add(packageManagerCombo, gbc)

        // API strategy
        gbc.gridx = 0
        gbc.gridy = 3
        gbc.fill = GridBagConstraints.NONE
        innerPanel.add(apiLabel, gbc)

        gbc.gridx = 1
        gbc.fill = GridBagConstraints.HORIZONTAL
        innerPanel.add(apiStrategyCombo, gbc)

        // Validation library (hidden for templates that opt out via supportsValidationSelection = false)
        gbc.gridx = 0
        gbc.gridy = 4
        gbc.fill = GridBagConstraints.NONE
        innerPanel.add(validationLibraryLabel, gbc)

        gbc.gridx = 1
        gbc.fill = GridBagConstraints.HORIZONTAL
        innerPanel.add(validationLibraryCombo, gbc)

        // Database (only shown when supportsDatabaseSelection = true)
        gbc.gridx = 0
        gbc.gridy = 5
        gbc.fill = GridBagConstraints.NONE
        innerPanel.add(databaseLabel, gbc)

        gbc.gridx = 1
        gbc.fill = GridBagConstraints.HORIZONTAL
        innerPanel.add(databaseCombo, gbc)

        gbc.gridx = 0
        gbc.gridwidth = 2
        gbc.gridy = 6
        innerPanel.add(preview, gbc)
        gbc.gridy = 7
        innerPanel.add(previewHint, gbc)

        applyTemplateVisibility(templateList.selectedValue as? ProjectTemplate)

        panel.add(innerPanel, BorderLayout.CENTER)
        return panel
    }

    override fun updateDataModel() {
        builder.usePreview = preview.isEnabled && preview.isSelected
        builder.packageManager = packageManagerCombo.selectedItem as PackageManager
        builder.apiStrategy = apiStrategyCombo.selectedItem as ApiStrategy
        builder.validationLibrary = validationLibraryCombo.selectedItem as ValidationLibrary
        builder.database = databaseCombo.selectedItem as Database
        val selected = templateList.selectedValue
        if (selected is ProjectTemplate) {
            builder.selectedTemplate = selected
        }
    }

    /** Keep first-seen category order and declaration order within each category. */
    private fun populateTemplateList() {
        for ((category, templates) in ProjectTemplate.entries.groupBy { it.category }) {
            templateListModel.addElement(category)
            templateListModel.addAll(templates)
        }
    }

    /**
     * Configures the template list with custom rendering and selection behavior.
     */
    private fun configureTemplateList() {
        templateList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        templateList.cellRenderer = TemplateCellRenderer()

        var previousIndex = -1
        templateList.addListSelectionListener {
            val selected = templateList.selectedValue
            if (selected is ProjectTemplate) {
                previousIndex = templateList.selectedIndex
                descriptionArea.text = selected.description
                descriptionArea.caretPosition = 0
                applyTemplateVisibility(selected)
            } else if (selected is TemplateCategory) {
                // Moving up over a header must not return to the same template.
                val idx = templateList.selectedIndex
                val target = if (idx > 0 && previousIndex == idx + 1) idx - 1 else idx + 1
                templateList.selectedIndex = target
                templateList.ensureIndexIsVisible(target)
            }
        }
        // Fire the same description and visibility update for the initial selection.
        templateList.setSelectedValue(builder.selectedTemplate, false)
    }

    /**
     * Toggles the validation-library and database combos based on the template's
     * supports* flags. Templates that ship their own data layer (TanStack Start, Remix,
     * Astro, Waku) hide the validation combo; templates without server-side persistence
     * hide the database combo.
     */
    private fun applyTemplateVisibility(template: ProjectTemplate?) {
        apiLabel.isVisible = template == ProjectTemplate.FULL_STACK
        apiStrategyCombo.isVisible = apiLabel.isVisible
        refreshPreview()
        val supportsValidation = template?.supportsValidationSelection ?: true
        validationLibraryLabel.isVisible = supportsValidation
        validationLibraryCombo.isVisible = supportsValidation

        val supportsDatabase = template?.supportsDatabaseSelection ?: false
        databaseLabel.isVisible = supportsDatabase
        databaseCombo.isVisible = supportsDatabase
    }

    private fun refreshPreview() {
        val template = templateList.selectedValue as? ProjectTemplate ?: return
        val reason =
            ReScriptPreview.unavailableReason(
                template,
                validationLibraryCombo.selectedItem as ValidationLibrary,
                apiStrategyCombo.selectedItem as ApiStrategy,
            )
        preview.isEnabled = reason == null
        if (reason != null) preview.isSelected = false
        previewHint.text =
            when {
                reason != null -> "Using ReScript 12. $reason"
                preview.isSelected -> "Preview compiler and runtime are pinned to the same version."
                else -> "ReScript 12 (stable) is selected."
            }
    }

    /**
     * Custom cell renderer that distinguishes category headers from template items.
     *
     * Category headers are rendered in bold; template items are indented.
     */
    private class TemplateCellRenderer : DefaultListCellRenderer() {
        override fun getListCellRendererComponent(
            list: JList<*>?,
            value: Any?,
            index: Int,
            isSelected: Boolean,
            cellHasFocus: Boolean,
        ): Component {
            val component = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
            when (value) {
                is TemplateCategory -> {
                    text = value.displayName
                    font = font.deriveFont(java.awt.Font.BOLD)
                    border = EmptyBorder(4, 4, 2, 4)
                    // Category headers are not selectable visually
                    background = list?.background ?: background
                    foreground = list?.foreground ?: foreground
                }

                is ProjectTemplate -> {
                    text = value.displayName
                    font = font.deriveFont(java.awt.Font.PLAIN)
                    border = EmptyBorder(2, 16, 2, 4)
                }
            }
            return component
        }
    }
}
