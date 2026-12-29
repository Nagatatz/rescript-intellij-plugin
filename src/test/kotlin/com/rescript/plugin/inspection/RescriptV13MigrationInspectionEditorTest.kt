package com.rescript.plugin.inspection

import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import com.rescript.plugin.util.RescriptCompilerVersion
import com.rescript.plugin.util.RescriptPaths
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(IntelliJPlatformExtension::class)
class RescriptV13MigrationInspectionEditorTest {
    private lateinit var myFixture: CodeInsightTestFixture

    @BeforeEach
    fun addContentRoot() {
        PsiTestUtil.addContentRoot(myFixture.module, myFixture.tempDirFixture.findOrCreateDir(""))
    }

    @AfterEach
    fun removeContentRoot() {
        PsiTestUtil.removeContentEntry(myFixture.module, myFixture.tempDirFixture.findOrCreateDir(""))
    }

    private fun openSource(
        text: String,
        expectedVersion: String,
    ) {
        val source = myFixture.addFileToProject("src/Main.res", text).virtualFile
        myFixture.configureFromExistingVirtualFile(source)
        assertEquals(expectedVersion, RescriptCompilerVersion.installed(myFixture.file.virtualFile))
    }

    @Test
    fun `a logging fix changes only the inspected expression`() {
        myFixture.addFileToProject(RescriptPaths.RESCRIPT_PACKAGE_JSON, """{"version":"13.0.0-alpha.7"}""")
        myFixture.enableInspections(RescriptV13MigrationInspection())
        openSource("""Js.log("Js.log") // Js.log(1)""", "13.0.0-alpha.7")
        myFixture.editor.caretModel.moveToOffset(1)
        assertTrue(myFixture.doHighlighting().any { it.description?.contains("ReScript 13") == true })
        myFixture.launchAction(myFixture.findSingleIntention("Replace Js.log with Console.log"))
        assertEquals("""Console.log("Js.log") // Js.log(1)""", myFixture.editor.document.text)
    }

    @Test
    fun `ReScript 12 has no migration warnings`() {
        myFixture.enableInspections(RescriptV13MigrationInspection(), RescriptStyleLintInspection())
        myFixture.addFileToProject(RescriptPaths.RESCRIPT_PACKAGE_JSON, """{"version":"12.3.2"}""")
        openSource("""Js.log(%re("/abc/"))""", "12.3.2")
        assertTrue(myFixture.doHighlighting().none { it.description?.contains("ReScript 13") == true })
    }

    @Test
    fun `standalone Belt disables both the migration and old style warning`() {
        myFixture.addFileToProject(RescriptPaths.RESCRIPT_PACKAGE_JSON, """{"version":"13.0.0"}""")
        myFixture.addFileToProject("rescript.json", """{"dependencies":["@rescript/belt"]}""")
        myFixture.enableInspections(RescriptV13MigrationInspection(), RescriptStyleLintInspection())
        openSource("let f = Belt.Array.map", "13.0.0")
        assertTrue(myFixture.doHighlighting().none { it.description?.contains("Belt", ignoreCase = true) == true })
    }
}
