package com.rescript.plugin.settings

import com.intellij.ide.ui.search.SearchableOptionContributor
import com.intellij.ide.ui.search.SearchableOptionProcessor

/** Indexes the same tab titles, labels and help text used by the ReScript settings page. */
class RescriptSettingsSearchContributor : SearchableOptionContributor() {
    override fun processOptions(processor: SearchableOptionProcessor) {
        var tab: String? = null
        for (entry in RescriptSettingsSchema.entries) {
            val label =
                when (entry) {
                    is SchemaEntry.Section -> {
                        tab = entry.title
                        entry.title
                    }

                    is SchemaEntry.Field<*> -> {
                        entry.searchLabel ?: continue
                    }
                }
            val tooltip = (entry as? SchemaEntry.Field<*>)?.tooltip
            processor.addOptions(
                listOfNotNull(label, tooltip).joinToString(" "),
                tab,
                label,
                RescriptConfigurable.ID,
                RescriptConfigurable.DISPLAY_NAME,
                false,
            )
        }
    }
}
