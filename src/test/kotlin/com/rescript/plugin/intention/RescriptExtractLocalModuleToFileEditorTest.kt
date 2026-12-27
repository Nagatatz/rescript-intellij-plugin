package com.rescript.plugin.intention

import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises the file and editor changes made by the extraction intention. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptExtractLocalModuleToFileEditorTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project

    @Test
    fun `extraction preserves trailing declarations and one undo restores the original file`() {
        val body = "let text = \"}\"\n// }\nlet kept = 42"
        val file = myFixture.configureByText("Source.res", "module <caret>Inner = {$body}\n\nlet rest = 1")
        val editor = myFixture.editor
        val original = editor.document.text
        val directory = checkNotNull(file.virtualFile.parent)
        val originalEditor = FileEditorManager.getInstance(project).getSelectedEditor(file.virtualFile)
        val element = file.findElementAt(editor.caretModel.offset)!!
        val intention = RescriptExtractLocalModuleToFileIntention()
        assertTrue(intention.isAvailable(project, editor, element))
        intention.invoke(project, editor, element)
        assertEquals("let rest = 1", editor.document.text)
        assertEquals("$body\n", directory.findChild("Inner.res")!!.contentsToByteArray().decodeToString())
        val undo = UndoManager.getInstance(project)
        assertTrue(undo.isUndoAvailable(originalEditor))
        undo.undo(originalEditor)
        assertEquals(original, editor.document.text)
        assertNull(directory.findChild("Inner.res"))
    }

    @Test
    fun `direct invocation leaves both files untouched when a sibling already exists`() {
        val sibling = myFixture.addFileToProject("Existing.res", "let original = 1")
        val file = myFixture.configureByText("Source.res", "module <caret>Existing = { let kept = 42 }")
        val editor = myFixture.editor
        val original = editor.document.text
        val element = file.findElementAt(editor.caretModel.offset)!!
        val intention = RescriptExtractLocalModuleToFileIntention()
        assertFalse(intention.isAvailable(project, editor, element))
        intention.invoke(project, editor, element)
        assertEquals(original, editor.document.text)
        assertEquals("let original = 1", sibling.text)
    }
}
