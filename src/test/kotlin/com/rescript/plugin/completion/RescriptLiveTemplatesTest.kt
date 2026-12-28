package com.rescript.plugin.completion

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.codeInsight.template.impl.LiveTemplateCompletionContributor
import com.intellij.codeInsight.template.impl.TemplateContextTypes
import com.intellij.codeInsight.template.impl.TemplateSettings
import com.intellij.openapi.project.Project
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(IntelliJPlatformExtension::class)
class RescriptLiveTemplatesTest {
    @Suppress("unused")
    private lateinit var myFixture: CodeInsightTestFixture

    @Suppress("unused")
    private lateinit var project: Project

    @Test
    fun `expands the standalone log template without a postfix receiver`() {
        myFixture.configureByText("Demo.res", "log<caret>")
        myFixture.type("\t")
        myFixture.checkResult("Console.log(<caret>)")
    }

    @Test
    fun `offers the ReScript function template in basic completion`() {
        LiveTemplateCompletionContributor.setShowTemplatesInTests(true, myFixture.testRootDisposable)
        myFixture.configureByText("Demo.res", "let<caret>")
        val elements = myFixture.completeBasic()
        val keys = myFixture.lookupElementStrings ?: elements?.map { it.lookupString }
        assertTrue(keys?.contains("letfn") == true, "Expected the ReScript letfn template, got $keys")
    }

    @Test
    fun `loads all 21 ReScript live templates into TemplateSettings`() {
        val rescriptTemplates =
            TemplateSettings.getInstance().templates.filter { it.groupName == "ReScript" }

        assertEquals(21, rescriptTemplates.size)

        val expectedKeys =
            setOf(
                "let",
                "letfn",
                "mod",
                "modt",
                "typ",
                "typv",
                "typr",
                "ext",
                "sw",
                "try",
                "for",
                "if",
                "ife",
                "pipe",
                "log",
                "@module",
                "@val",
                "@send",
                "@get",
                "@set",
                "comp",
            )
        assertEquals(expectedKeys, rescriptTemplates.map { it.key }.toSet())
    }

    @Test
    fun `binds ReScript live templates to the ReScript template context`() {
        val template = TemplateSettings.getInstance().getTemplate("let", "ReScript")
        assertNotNull(template)

        val rescriptContext = TemplateContextTypes.getByClass(RescriptTemplateContextType::class.java)
        assertTrue(template!!.templateContext.isEnabled(rescriptContext))

        val file = myFixture.configureByText("Demo.res", "let x = 1\n")
        val actionContext = TemplateActionContext.expanding(file, myFixture.editor)
        assertTrue(rescriptContext.isInContext(actionContext))
    }
}
