package com.rescript.plugin.settings

import com.intellij.openapi.components.serviceOrNull
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.util.ui.FormBuilder
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTabbedPane
import javax.swing.SwingUtilities

/**
 * Project [SearchableConfigurable] for the ReScript plugin, accessible via
 * Settings > Languages & Frameworks > ReScript.
 *
 * Layout, labels, tooltips, and default values are driven by
 * [RescriptSettingsSchema]; this class only coordinates the UI lifecycle
 * (FormBuilder assembly, isModified / apply / reset walks) and the LSP and
 * reanalyze-server side effects triggered by Apply.
 */
class RescriptConfigurable(
    private val project: Project,
) : SearchableConfigurable {
    private var tabs: JTabbedPane? = null
    private var components: Map<String, SettingComponent<*>> = emptyMap()

    override fun getId(): String = ID

    override fun getDisplayName(): String = DISPLAY_NAME

    override fun createComponent(): JComponent {
        val built = mutableMapOf<String, SettingComponent<*>>()
        val forms = linkedMapOf<String, FormBuilder>()
        lateinit var builder: FormBuilder
        for (entry in RescriptSettingsSchema.entries) {
            when (entry) {
                is SchemaEntry.Section -> {
                    builder = FormBuilder.createFormBuilder()
                    forms[entry.title] = builder
                }

                is SchemaEntry.Field<*> -> {
                    val descriptor = entry.descriptor
                    val component = descriptor.createComponent(project)
                    built[descriptor.id] = component
                    val control = component.swing
                    control.name = descriptor.id
                    val label = entry.label?.let { JLabel(it).apply { labelFor = control } }
                    if (label != null) {
                        builder.addLabeledComponent(label, control)
                    } else {
                        builder.addComponent(control)
                    }
                    entry.enabledBy?.let { parentId ->
                        val parent = built.getValue(parentId).swing as JCheckBox

                        // Item events fire for both user actions and programmatic changes during reset.
                        fun refresh() {
                            control.isEnabled = parent.isSelected
                            label?.isEnabled = parent.isSelected
                        }
                        parent.addItemListener { refresh() }
                        refresh()
                    }
                    entry.tooltip?.let { builder.addTooltip(it) }
                }
            }
        }
        components = built
        val pane = JTabbedPane()
        for ((title, form) in forms) {
            pane.addTab(title, form.addComponentFillVertically(JPanel(), 0).panel)
        }
        tabs = pane
        return pane
    }

    /** Select a matching tab without moving keyboard focus out of the IDE search box. */
    override fun enableSearch(option: String): Runnable? {
        val query = option.trim().ifEmpty { return null }
        return Runnable {
            val pane = tabs ?: return@Runnable
            val titleIndex =
                (0 until pane.tabCount).firstOrNull { pane.getTitleAt(it).contains(query, ignoreCase = true) }
            if (titleIndex != null) {
                pane.selectedIndex = titleIndex
                return@Runnable
            }
            val fields = fieldEntries()
            val match =
                fields.firstOrNull { it.searchLabel?.contains(query, ignoreCase = true) == true }
                    ?: fields.firstOrNull { it.tooltip?.contains(query, ignoreCase = true) == true }
            if (match != null) reveal(componentFor(match).swing)
        }
    }

    private fun reveal(control: JComponent) {
        val pane = tabs ?: return
        val index = (0 until pane.tabCount).first { SwingUtilities.isDescendingFrom(control, pane.getComponentAt(it)) }
        pane.selectedIndex = index
    }

    override fun isModified(): Boolean {
        val settings = RescriptProjectSettings.getInstance(project)
        return fieldEntries().any { entry -> entryIsModified(entry, settings) }
    }

    @Suppress("UnstableApiUsage")
    @Throws(ConfigurationException::class)
    override fun apply() {
        // Validate filesystem paths before writing any value, preserving the
        // original "abort-on-first-failure" order from the legacy apply() flow.
        validatePath("lspServerPath", RescriptSettingsValidator::validateLspPath)
        validatePath("nodePath", RescriptSettingsValidator::validateNodePath)
        validatePath("rescriptBinaryPath", RescriptSettingsValidator::validateRescriptBinaryPath)
        validatePath("platformPath", RescriptSettingsValidator::validatePlatformPath)
        validatePath("runtimePath", RescriptSettingsValidator::validateRuntimePath)

        val settings = RescriptProjectSettings.getInstance(project)
        val previousReanalyzeEnabled = settings.reanalyzeServerEnabled
        for (entry in fieldEntries()) {
            applyEntry(entry, settings)
        }

        val newReanalyzeEnabled = settings.reanalyzeServerEnabled
        if (newReanalyzeEnabled != previousReanalyzeEnabled) {
            val serverService =
                project.serviceOrNull<com.rescript.plugin.analysis.RescriptReanalyzeServerService>()
            if (newReanalyzeEnabled) {
                serverService?.startServer()
            } else {
                serverService?.stopServer()
            }
        }

        com.intellij.platform.lsp.api.LspClientManager
            .getInstance(project)
            .stopAndRestartClientsIfNeeded(com.rescript.plugin.lsp.RescriptLspServerSupportProvider::class.java)
    }

    override fun reset() {
        val settings = RescriptProjectSettings.getInstance(project)
        for (entry in fieldEntries()) {
            resetEntry(entry, settings)
        }
    }

    override fun disposeUIResources() {
        tabs = null
        components = emptyMap()
    }

    private fun fieldEntries(): List<SchemaEntry.Field<*>> =
        RescriptSettingsSchema.entries.filterIsInstance<SchemaEntry.Field<*>>()

    /**
     * Type-safe accessor for the heterogeneous [components] map. The cast
     * is safe by construction: each field entry was registered into the
     * map under `entry.descriptor.id` with a matching
     * `SettingComponent<T>` during `createComponent()`, so retrieving by
     * the same entry guarantees the runtime type lines up with the
     * declared `T`.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> componentFor(entry: SchemaEntry.Field<T>): SettingComponent<T> =
        components[entry.descriptor.id] as SettingComponent<T>

    /**
     * Reveal an invalid path even if the user clicked Apply from another tab.
     *
     * @param id the path descriptor to validate
     * @param validate the validator for this path
     */
    @Suppress("UNCHECKED_CAST")
    private fun validatePath(
        id: String,
        validate: (String) -> Unit,
    ) {
        val component = components.getValue(id) as SettingComponent<String>
        try {
            validate(component.getValue())
        } catch (error: ConfigurationException) {
            reveal(component.swing)
            component.swing.requestFocusInWindow()
            throw error
        }
    }

    private fun <T> entryIsModified(
        entry: SchemaEntry.Field<T>,
        settings: RescriptProjectSettings,
    ): Boolean = componentFor(entry).getValue() != entry.descriptor.currentValue(settings)

    private fun <T> applyEntry(
        entry: SchemaEntry.Field<T>,
        settings: RescriptProjectSettings,
    ) {
        entry.descriptor.applyValue(settings, componentFor(entry).getValue())
    }

    private fun <T> resetEntry(
        entry: SchemaEntry.Field<T>,
        settings: RescriptProjectSettings,
    ) {
        componentFor(entry).setValue(entry.descriptor.currentValue(settings))
    }

    /** Shared identity for the configurable and its search index entries. */
    companion object {
        internal const val ID = "com.rescript.plugin.settings"
        internal const val DISPLAY_NAME = "ReScript"
    }
}
