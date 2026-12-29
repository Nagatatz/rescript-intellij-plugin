package com.rescript.plugin.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks the schema used to construct the project settings form. */
class RescriptSettingsSchemaTest {
    @Test
    fun `all settings belong to named nonempty sections`() {
        val fields = RescriptSettingsSchema.entries.filterIsInstance<SchemaEntry.Field<*>>()
        val entries = RescriptSettingsSchema.entries
        val titles = entries.filterIsInstance<SchemaEntry.Section>().map { it.title }
        assertEquals(20, fields.size, "should expose all 20 persisted settings")
        assertEquals(listOf("General", "Editor", "Code Quality", "Advanced"), titles)
        assertTrue(entries.first() is SchemaEntry.Section)
        entries.forEachIndexed { index, entry ->
            if (entry is SchemaEntry.Section) {
                assertTrue(entry.title.isNotBlank())
                assertTrue(entries.getOrNull(index + 1) is SchemaEntry.Field<*>)
            }
        }
    }

    @Test
    fun `descriptor ids are unique`() {
        val ids =
            RescriptSettingsSchema.entries
                .filterIsInstance<SchemaEntry.Field<*>>()
                .map { it.descriptor.id }
        assertEquals(ids.size, ids.toSet().size, "descriptor ids must be unique for component lookup")
    }

    @Test
    fun `path descriptor ids are classified consistently`() {
        val pathIds =
            RescriptSettingsSchema.entries
                .filterIsInstance<SchemaEntry.Field<*>>()
                .mapNotNull { (it.descriptor as? PathDescriptor)?.id }
                .toSet()

        assertEquals(RescriptSettingsSchema.pathDescriptorIds, pathIds)
    }

    @Test
    fun `every descriptor round-trips against RescriptProjectSettings`() {
        val settings = RescriptProjectSettings()
        RescriptSettingsSchema.entries
            .filterIsInstance<SchemaEntry.Field<*>>()
            .forEach { entry -> roundTrip(entry, settings) }
    }

    @Test
    fun `layout begins with package roots and ends with the log level`() {
        val fields = RescriptSettingsSchema.entries.filterIsInstance<SchemaEntry.Field<*>>()
        assertEquals("packageRoots", fields.first().descriptor.id)
        assertEquals("lspServerPath", fields[1].descriptor.id)
        assertEquals("logLevel", fields.last().descriptor.id)
    }

    @Test
    fun `dependent controls reference an earlier checkbox on the same tab`() {
        val parents = mutableSetOf<String>()
        var dependentCount = 0
        for (entry in RescriptSettingsSchema.entries) {
            when (entry) {
                is SchemaEntry.Section -> {
                    parents.clear()
                }

                is SchemaEntry.Field<*> -> {
                    entry.enabledBy?.let {
                        assertTrue(it in parents, entry.descriptor.id)
                        dependentCount++
                    }
                    if (entry.descriptor is BoolDescriptor) parents.add(entry.descriptor.id)
                }
            }
        }
        assertEquals(4, dependentCount)
    }

    private fun <T> roundTrip(
        entry: SchemaEntry.Field<T>,
        settings: RescriptProjectSettings,
    ) {
        val original = entry.descriptor.currentValue(settings)
        entry.descriptor.applyValue(settings, original)
        assertEquals(original, entry.descriptor.currentValue(settings))
    }
}
