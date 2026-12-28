package com.rescript.plugin.codevision

import com.intellij.codeInsight.hints.VcsCodeVisionLanguageContext
import com.intellij.openapi.util.JDOMUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import com.rescript.plugin.lang.psi.RescriptElementTypes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises registration through the VCS module and the ReScript declaration predicate. */
@Suppress("UnstableApiUsage")
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptVcsCodeVisionContextTest {
    private lateinit var myFixture: CodeInsightTestFixture

    @Test
    fun `VCS declaration is optional and registration is confined to its descriptor`() {
        val loader = javaClass.classLoader
        val main = loader.getResourceAsStream("META-INF/plugin.xml")!!.use { JDOMUtil.load(it) }
        val dependency = main.getChildren("depends").single { it.textTrim == "com.intellij.modules.vcs" }
        assertEquals("true", dependency.getAttributeValue("optional"))
        assertEquals("rescript-vcs.xml", dependency.getAttributeValue("config-file"))
        assertTrue(main.getChildren("extensions").none { it.getChild("vcs.codeVisionLanguageContext") != null })
    }

    @Test
    fun `platform VCS extension accepts ReScript declarations and rejects unrelated elements`() {
        val file = myFixture.configureByText("Example.res", "let value = 1")
        val registered = VcsCodeVisionLanguageContext.providersExtensionPoint.forLanguage(file.language)
        val context = assertInstanceOf(RescriptVcsCodeVisionContext::class.java, registered)
        val declaration = file.children.first { it.node.elementType == RescriptElementTypes.LET_DECLARATION }
        assertTrue(context.isAccepted(declaration))
        assertFalse(context.isAccepted(file))
    }
}
