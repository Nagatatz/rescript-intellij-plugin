package com.rescript.plugin.intention

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises the final document check after a background constructor search. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptRenameVariantConstructorIntentionTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project

    @Test
    fun `a stale second file cancels every replacement even when the word still matches`() {
        val source = "let x = Foo"
        val declaration = "type t = | Foo"
        val first = myFixture.addFileToProject("First.res", declaration).virtualFile
        val second = myFixture.addFileToProject("Second.res", source).virtualFile
        val files = mapOf(first to declaration, second to source)
        val result =
            RescriptConstructorOccurrenceFinder.Result(
                files.flatMap { (file, text) -> RescriptConstructorOccurrenceFinder.findInText(file, text, "Foo") },
                truncated = false,
                snapshots = files,
                name = "Foo",
            )
        val manager = FileDocumentManager.getInstance()
        val changed = manager.getDocument(second)!!
        WriteCommandAction.runWriteCommandAction(project) {
            changed.insertString(source.length, ".value")
            assertFalse(RescriptRenameVariantConstructorIntention.replaceIfCurrent(result, "Foo", "Longer"))
        }
        assertEquals(declaration, manager.getDocument(first)!!.text)
        assertEquals("let x = Foo.value", changed.text)
    }

    @Test
    fun `fresh hits are applied from the end while keeping module qualifiers`() {
        val source = "type t = Foo\nlet x = (Foo, Foo.Foo)"
        val file = myFixture.configureByText("Example.res", source).virtualFile
        val result =
            RescriptConstructorOccurrenceFinder.Result(
                RescriptConstructorOccurrenceFinder.findInText(file, source, "Foo"),
                truncated = false,
                snapshots = mapOf(file to source),
                name = "Foo",
            )
        WriteCommandAction.runWriteCommandAction(project) {
            assertTrue(RescriptRenameVariantConstructorIntention.replaceIfCurrent(result, "Foo", "Longer"))
        }
        assertEquals("type t = Longer\nlet x = (Longer, Foo.Longer)", myFixture.editor.document.text)
    }

    @Test
    fun `same spelling in two variant types cancels the rename`() {
        val source = "type a = Foo | A\ntype b = Foo | B\nlet x = Foo"
        val file = myFixture.configureByText("Ambiguous.res", source).virtualFile
        val result =
            RescriptConstructorOccurrenceFinder.Result(
                RescriptConstructorOccurrenceFinder.findInText(file, source, "Foo"),
                truncated = false,
                snapshots = mapOf(file to source),
                name = "Foo",
            )
        WriteCommandAction.runWriteCommandAction(project) {
            assertFalse(RescriptRenameVariantConstructorIntention.replaceIfCurrent(result, "Foo", "Longer"))
        }
        assertEquals(source, myFixture.editor.document.text)
    }
}
