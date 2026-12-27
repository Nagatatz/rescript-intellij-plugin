package com.rescript.plugin.refactor

import com.intellij.openapi.project.Project
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Exercises the refactoring against an editor with opens on both sides of the selection. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptIntroduceConstantDocumentTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project

    @Test
    fun `a later open does not shift the replacement into unrelated code`() {
        myFixture.configureByText("Example.res", "open Belt\nlet x = <selection>42</selection>\nopen Later")
        val editor = myFixture.editor
        RescriptIntroduceConstantHandler().invoke(project, editor, myFixture.file, null)
        assertEquals("open Belt\nlet value = 42\n\nlet x = value\nopen Later", editor.document.text)
        assertEquals("value", editor.selectionModel.selectedText)
    }

    @Test
    fun `existing names and local parameters do not shadow the extracted value`() {
        myFixture.configureByText("Example.res", "let value = 1\nlet f = value2 => <selection>42</selection>")
        val editor = myFixture.editor
        RescriptIntroduceConstantHandler().invoke(project, editor, myFixture.file, null)
        assertEquals("let value3 = 42\n\nlet value = 1\nlet f = value2 => value3", editor.document.text)
        assertEquals("value3", editor.selectionModel.selectedText)
    }
}
