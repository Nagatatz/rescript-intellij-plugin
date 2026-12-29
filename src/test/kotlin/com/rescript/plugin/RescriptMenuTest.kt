package com.rescript.plugin

import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercise registered actions, including plugin.xml references and original keymap IDs. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptMenuTest {
    @Test
    fun testToolsMenu() {
        checkGroup(
            "ToolsMenu",
            "ToolsGroup",
            listOf(
                "ShowModuleDiagram",
                "ShowSwitchFlow",
                "ShowTypeImpact",
                "ShowInteropRiskMap",
                "RestartLsp",
                "DumpLspState",
                "OpenSettings",
            ),
        )
    }

    @Test
    fun testNavigateMenu() {
        checkGroup(
            "GoToMenu",
            "NavigateGroup",
            listOf("SwitchFile", "CreateInterface", "GotoImplementation", "OpenCompiledJs", "DebugCompiledJs"),
        )
    }

    private fun checkGroup(
        parent: String,
        group: String,
        children: List<String>,
    ) {
        val manager = ActionManager.getInstance()
        val submenu = manager.getAction("ReScript.$group") as ActionGroup
        assertTrue(submenu.isPopup)
        val topLevel = (manager.getAction(parent) as ActionGroup).getChildren(null)
        assertEquals(1, topLevel.count { it === submenu })
        val actions = children.map { requireNotNull(manager.getAction("ReScript.$it")) }
        assertTrue(topLevel.none { it in actions })
        assertEquals(actions, submenu.getChildren(null).filter { it in actions })
    }
}
