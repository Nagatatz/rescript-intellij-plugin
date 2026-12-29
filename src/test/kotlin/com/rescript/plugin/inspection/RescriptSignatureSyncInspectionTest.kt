package com.rescript.plugin.inspection

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises the signature inspection against paired project files and live editor buffers. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptSignatureSyncInspectionTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project

    private fun inspect(file: PsiFile): List<ProblemDescriptor> {
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
        file.accept(RescriptSignatureSyncInspection().buildVisitor(holder, true))
        return holder.results
    }

    @Test
    fun `private helpers are not missing exports and type mismatches belong to the compiler`() {
        val source = myFixture.addFileToProject("Demo.res", "let helper = 42\nlet visible = helper")
        val signature = myFixture.addFileToProject("Demo.resi", "let visible: string")
        assertTrue(inspect(source).isEmpty())
        assertTrue(inspect(signature).isEmpty())
    }

    @Test
    fun `reports only missing top level exports on their identifiers`() {
        myFixture.addFileToProject(
            "Demo.res",
            "module M = { let missing = 1 }\nlet rec run = () => ()\nexternal log: int => unit = \"log\"",
        )
        val signature =
            myFixture.addFileToProject(
                "Demo.resi",
                "module M: {}\nlet run: unit => unit\nlet log: int => unit\nlet missing: int\ntype model",
            )
        val problems = inspect(signature)
        assertEquals(listOf("missing", "model"), problems.map { it.psiElement.text })
        assertTrue(problems.all { it.descriptionTemplate.contains("Demo.res") })
    }

    @Test
    fun `a value cannot satisfy a type export with the same name`() {
        myFixture.addFileToProject("Demo.res", "let model = 42")
        val signature = myFixture.addFileToProject("Demo.resi", "type model")
        assertEquals("model", inspect(signature).single().psiElement.text)
    }

    @Test
    fun `leaves includes and recursive groups to the compiler`() {
        myFixture.addFileToProject("Include.res", "include Other")
        val included = myFixture.addFileToProject("Include.resi", "let inherited: int")
        assertTrue(inspect(included).isEmpty())
        myFixture.addFileToProject("Rec.res", "let rec f = () => g() and g = () => ()")
        val recursive = myFixture.addFileToProject("Rec.resi", "let g: unit => unit")
        assertTrue(inspect(recursive).isEmpty())
    }

    @Test
    fun `missing counterpart and incomplete implementation do not produce a warning`() {
        val signature = myFixture.addFileToProject("Demo.resi", "let run: int")
        assertTrue(inspect(signature).isEmpty())
        myFixture.addFileToProject("Demo.res", "let = 1")
        assertTrue(inspect(signature).isEmpty())
    }

    @Test
    fun `reads unsaved implementation edits and never overwrites an unsaved interface`() {
        val source = myFixture.addFileToProject("Demo.res", "let helper = 1")
        val signature = myFixture.addFileToProject("Demo.resi", "let run: int")
        val documents = PsiDocumentManager.getInstance(project)
        val sourceBuffer = requireNotNull(documents.getDocument(source))
        val signatureBuffer = requireNotNull(documents.getDocument(signature))
        val files = FileDocumentManager.getInstance()
        files.saveDocument(sourceBuffer)
        files.saveDocument(signatureBuffer)
        val problem = inspect(signature).single()
        val fix = requireNotNull(problem.fixes).single()
        assertFalse(fix.startInWriteAction())

        WriteCommandAction.runWriteCommandAction(project) {
            signatureBuffer.insertString(signatureBuffer.textLength, "\n// pending edit")
        }
        documents.commitDocument(signatureBuffer)
        assertTrue(inspect(signature).single().fixes.isNullOrEmpty())
        fix.applyFix(project, problem)
        assertEquals("let run: int\n// pending edit", signatureBuffer.text)

        WriteCommandAction.runWriteCommandAction(project) {
            sourceBuffer.insertString(sourceBuffer.textLength, "\nlet run = helper")
        }
        documents.commitDocument(sourceBuffer)
        assertTrue(files.isDocumentUnsaved(sourceBuffer))
        assertTrue(inspect(signature).isEmpty())
    }
}
