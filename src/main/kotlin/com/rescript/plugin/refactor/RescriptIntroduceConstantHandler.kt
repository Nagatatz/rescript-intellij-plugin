package com.rescript.plugin.refactor

import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.TokenType
import com.intellij.refactoring.RefactoringActionHandler
import com.rescript.plugin.lang.RescriptLexer
import com.rescript.plugin.lang.psi.RescriptFile
import com.rescript.plugin.lang.RescriptTokenTypes as T

/**
 * Handles the Introduce Constant refactoring for ReScript.
 *
 * Extracts a literal value (string, number, or boolean) from the selected text
 * into a top-level `let` binding and replaces the original occurrence(s) with
 * the new constant name.
 *
 * @see RefactoringActionHandler
 * @see RescriptRefactoringSupportProvider which can register this handler
 */
class RescriptIntroduceConstantHandler : RefactoringActionHandler {
    override fun invoke(
        project: Project,
        editor: Editor,
        file: PsiFile,
        dataContext: DataContext?,
    ) {
        if (file !is RescriptFile) return

        val selectedText = editor.selectionModel.selectedText
        if (selectedText.isNullOrBlank()) return
        if (!isLiteral(selectedText)) return

        val selectionStart = editor.selectionModel.selectionStart
        val selectionEnd = editor.selectionModel.selectionEnd
        val document = editor.document

        val source = document.text
        val insertOffset = findInsertOffset(source)
        if (insertOffset > selectionStart) return
        val constName = availableName(suggestName(selectedText), source)
        val binding = generateBinding(constName, selectedText)

        WriteCommandAction.runWriteCommandAction(project, "Introduce Constant", null, {
            if (document.text != source) return@runWriteCommandAction
            // Replace at the original offsets before the earlier insertion moves the selection.
            document.replaceString(selectionStart, selectionEnd, constName)
            document.insertString(insertOffset, "$binding\n\n")

            // Position caret at the constant name for renaming
            val nameStart = insertOffset + "let ".length
            editor.selectionModel.setSelection(nameStart, nameStart + constName.length)
            editor.caretModel.moveToOffset(nameStart + constName.length)
        })
    }

    override fun invoke(
        project: Project,
        elements: Array<out PsiElement>,
        dataContext: DataContext?,
    ) {
        // Not used — extraction requires an editor with a selection
    }

    /** Literal recognition, binding generation and file header handling. */
    companion object {
        // Pattern for numeric literals (integers and floats)
        private val NUMBER_PATTERN = Regex("""^-?\d+\.?\d*$""")

        // Pattern for string literals (double-quoted)
        private val STRING_PATTERN = Regex("""^"[^"]*"$""")

        // Pattern for template string literals
        private val TEMPLATE_PATTERN = Regex("""^`[^`]*`$""")

        /**
         * Checks whether the given text represents a literal value.
         *
         * @param text the selected text
         * @return true if the text is a string, number, boolean, or template literal
         */
        internal fun isLiteral(text: String): Boolean {
            val trimmed = text.trim()
            return NUMBER_PATTERN.matches(trimmed) ||
                STRING_PATTERN.matches(trimmed) ||
                TEMPLATE_PATTERN.matches(trimmed) ||
                trimmed == "true" ||
                trimmed == "false"
        }

        /**
         * Suggests a constant name based on the literal value.
         *
         * @param literal the literal value
         * @return a suggested name (e.g., "value", "message", "flag")
         */
        internal fun suggestName(literal: String): String {
            val trimmed = literal.trim()
            return when {
                NUMBER_PATTERN.matches(trimmed) -> "value"
                trimmed == "true" || trimmed == "false" -> "flag"
                STRING_PATTERN.matches(trimmed) || TEMPLATE_PATTERN.matches(trimmed) -> "message"
                else -> "constant"
            }
        }

        /** Avoid both top-level collisions and local bindings that would shadow the replacement. */
        private fun availableName(
            base: String,
            source: String,
        ): String {
            val used = mutableSetOf<String>()
            val lexer = RescriptLexer()
            lexer.start(source)
            while (lexer.tokenType != null) {
                if (lexer.tokenType == T.LIDENT) used.add(lexer.tokenText)
                lexer.advance()
            }
            if (base !in used) return base
            var suffix = 2
            while ("$base$suffix" in used) suffix++
            return "$base$suffix"
        }

        /**
         * Generates a `let` binding string for the constant.
         *
         * @param name the constant name
         * @param value the literal value
         * @return the binding text (e.g., `let value = 42`)
         */
        internal fun generateBinding(
            name: String,
            value: String,
        ): String = "let $name = $value"

        /**
         * Return the end of the leading block of open directives. Once a declaration starts,
         * any later open could be local to a different scope or occur after the selected literal.
         * Lexer offsets include CRLF and the newline consumed by single-line comments.
         */
        internal fun findInsertOffset(text: String): Int {
            val lexer = RescriptLexer()
            lexer.start(text)
            var lastOpenEnd = 0
            var inOpen = false
            while (lexer.tokenType != null) {
                when (lexer.tokenType) {
                    TokenType.WHITE_SPACE, T.MULTI_COMMENT -> {
                        // Ignore trivia while locating the declaration boundary.
                    }

                    T.EOL, T.SINGLE_COMMENT -> {
                        if (inOpen) lastOpenEnd = lexer.tokenEnd
                        inOpen = false
                    }

                    T.OPEN -> {
                        inOpen = true
                    }

                    T.UIDENT, T.DOT, T.EXCLAMATION_MARK, T.SEMI -> {
                        if (!inOpen) return lastOpenEnd
                    }

                    else -> {
                        return lastOpenEnd
                    }
                }
                lexer.advance()
            }
            return if (inOpen) text.length else lastOpenEnd
        }
    }
}
