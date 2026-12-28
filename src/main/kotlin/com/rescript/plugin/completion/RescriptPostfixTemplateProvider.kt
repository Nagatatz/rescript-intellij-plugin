package com.rescript.plugin.completion

import com.intellij.codeInsight.template.postfix.templates.PostfixTemplate
import com.intellij.codeInsight.template.postfix.templates.PostfixTemplateProvider
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.PsiTreeUtil
import com.rescript.plugin.RescriptLanguage
import com.rescript.plugin.lang.RescriptTokenTypes

/**
 * Provides postfix completion templates for ReScript expressions.
 *
 * Supports the following templates triggered by typing `.` after an expression:
 * - `.switch` -> `switch expr { | _ => }`
 * - `.pipe` -> `expr->`
 * - `.log` -> `Console.log(expr)`
 * - `.some` -> `Some(expr)`
 * - `.ok` -> `Ok(expr)`
 * - `.error` -> `Error(expr)`
 * - `.ignore` -> `expr->ignore`
 * - `.promise` -> `expr->Promise.then(result => { ... })`
 * - `.await` -> `await expr`
 */
class RescriptPostfixTemplateProvider : PostfixTemplateProvider {
    private val templates: Set<PostfixTemplate> =
        TEMPLATE_DEFINITIONS
            .map { def ->
                RescriptSimplePostfixTemplate(def.name, def.example, def.expand, this)
            }.toSet()

    override fun getPresentableName(): String = "ReScript"

    override fun getTemplates(): Set<PostfixTemplate> = templates

    override fun isTerminalSymbol(currentChar: Char): Boolean = currentChar == '.'

    override fun preExpand(
        file: PsiFile,
        editor: Editor,
    ) {}

    override fun afterExpand(
        file: PsiFile,
        editor: Editor,
    ) {}

    override fun preCheck(
        copyFile: PsiFile,
        realEditor: Editor,
        currentOffset: Int,
    ): PsiFile = copyFile

    companion object {
        private val NON_APPLICABLE_TOKENS =
            setOf(
                RescriptTokenTypes.SINGLE_COMMENT,
                RescriptTokenTypes.MULTI_COMMENT,
                RescriptTokenTypes.STRING_VALUE,
                RescriptTokenTypes.JS_STRING_OPEN,
                RescriptTokenTypes.JS_STRING_CLOSE,
            )

        /** Only a completed string ending exactly at the postfix key can be its receiver. */
        fun isRescriptApplicable(
            context: PsiElement,
            expressionEnd: Int? = null,
        ): Boolean {
            if (context.containingFile?.language != RescriptLanguage) return false
            val tokenType = context.node?.elementType ?: return false
            // A postfix key can occur inside an escaped identifier or a string.
            if (expressionEnd != null && context.textRange.endOffset != expressionEnd) return false
            if (tokenType == RescriptTokenTypes.STRING_VALUE && expressionEnd != null) {
                val literal = context.text
                if (literal.length < 2 || literal.first() != '"' || literal.last() != '"') return false
                var index = literal.lastIndex - 1
                while (index > 0 && literal[index] == '\\') index--
                return (literal.lastIndex - 1 - index) % 2 == 0
            }
            return tokenType !in NON_APPLICABLE_TOKENS
        }
    }
}

/**
 * Result of expanding a postfix template expression.
 *
 * @param text the replacement text
 * @param caretOffset the caret position relative to the replacement start
 */
data class ExpandResult(
    val text: String,
    val caretOffset: Int = text.length,
)

/**
 * Definition of a postfix template expansion.
 *
 * @param name the template trigger name (e.g., "switch")
 * @param example the example shown in the completion popup
 * @param expand function that transforms the original expression text into an [ExpandResult]
 */
data class TemplateDefinition(
    val name: String,
    val example: String,
    val expand: (expr: String) -> ExpandResult,
)

/** All postfix template definitions in a data-driven list. */
private val TEMPLATE_DEFINITIONS =
    listOf(
        TemplateDefinition("switch", "switch expr { | _ => }") { expr ->
            val text = "switch $expr { | _ => }"
            ExpandResult(text, text.length - 1)
        },
        TemplateDefinition("pipe", "expr->") { expr ->
            ExpandResult("$expr->")
        },
        TemplateDefinition("log", "Console.log(expr)") { expr ->
            ExpandResult("Console.log($expr)")
        },
        TemplateDefinition("some", "Some(expr)") { expr ->
            ExpandResult("Some($expr)")
        },
        TemplateDefinition("ok", "Ok(expr)") { expr ->
            ExpandResult("Ok($expr)")
        },
        TemplateDefinition("error", "Error(expr)") { expr ->
            ExpandResult("Error($expr)")
        },
        TemplateDefinition("ignore", "expr->ignore") { expr ->
            ExpandResult("$expr->ignore")
        },
        TemplateDefinition("promise", "expr->Promise.then(result => { ... })") { expr ->
            val text = "$expr->Promise.then(result => {\n  \n})"
            ExpandResult(text, expr.length + "->Promise.then(result => {\n  ".length)
        },
        TemplateDefinition("await", "await expr") { expr ->
            ExpandResult("await $expr")
        },
    )

/**
 * Data-driven postfix template that delegates expansion to a [TemplateDefinition].
 *
 * Replaces the expression before the dot with the result of [expand] and positions the caret.
 */
private class RescriptSimplePostfixTemplate(
    name: String,
    example: String,
    private val expand: (expr: String) -> ExpandResult,
    provider: PostfixTemplateProvider,
) : PostfixTemplate(null, name, ".$name", example, provider) {
    override fun isApplicable(
        context: PsiElement,
        copyDocument: Document,
        newOffset: Int,
    ): Boolean =
        RescriptPostfixTemplateProvider.isRescriptApplicable(context, newOffset) &&
            findExpressionRange(context) != null

    override fun expand(
        context: PsiElement,
        editor: Editor,
    ) {
        val document = editor.document
        val exprRange = findExpressionRange(context) ?: return
        if (exprRange.endOffset != editor.caretModel.offset) return
        val exprText = document.getText(exprRange)
        val result = expand(exprText)
        document.replaceString(exprRange.startOffset, exprRange.endOffset, result.text)
        editor.caretModel.moveToOffset(exprRange.startOffset + result.caretOffset)
    }
}

private val ATOM_TOKENS =
    setOf(
        RescriptTokenTypes.LIDENT,
        RescriptTokenTypes.UIDENT,
        RescriptTokenTypes.INT_VALUE,
        RescriptTokenTypes.FLOAT_VALUE,
        RescriptTokenTypes.BOOL_VALUE,
        RescriptTokenTypes.CHAR_VALUE,
        RescriptTokenTypes.STRING_VALUE,
        RescriptTokenTypes.POLY_VARIANT,
        RescriptTokenTypes.SOME,
        RescriptTokenTypes.NONE,
        RescriptTokenTypes.UNIT,
        RescriptTokenTypes.UNDERSCORE,
    )

private val CLOSING_TO_OPENING =
    mapOf(
        RescriptTokenTypes.RPAREN to RescriptTokenTypes.LPAREN,
        RescriptTokenTypes.RBRACKET to RescriptTokenTypes.LBRACKET,
        RescriptTokenTypes.RBRACE to RescriptTokenTypes.LBRACE,
    )

private val CALLABLE_BEFORE_DELIM =
    setOf(
        RescriptTokenTypes.LIDENT,
        RescriptTokenTypes.UIDENT,
        RescriptTokenTypes.SOME,
        RescriptTokenTypes.RPAREN,
        RescriptTokenTypes.RBRACKET,
    )

// Only follow named members and pipe targets. A grouped lambda needs a real expression parser.
private val CHAIN_TARGETS =
    setOf(
        RescriptTokenTypes.LIDENT,
        RescriptTokenTypes.UIDENT,
        RescriptTokenTypes.SOME,
        RescriptTokenTypes.NONE,
    )

private val CHAIN_TOKENS =
    setOf(
        RescriptTokenTypes.DOT,
        RescriptTokenTypes.RIGHT_ARROW,
        RescriptTokenTypes.PIPE_FORWARD,
    )

/**
 * Walks backward from [context] to find the full ReScript expression range ending at [context].
 *
 * Returns `null` if [context] is not a valid expression end or has unmatched delimiters.
 */
internal fun findExpressionRange(context: PsiElement): TextRange? {
    val endOffset = context.textRange.endOffset
    var startLeaf = consumeSegment(context) ?: return null

    while (true) {
        val prev = prevNonWhitespaceLeaf(startLeaf) ?: break
        val prevType = prev.node?.elementType ?: break
        if (prevType !in CHAIN_TOKENS) break
        if (startLeaf.node?.elementType !in CHAIN_TARGETS) return null
        val beforeChain = chainReceiver(prev) ?: return null
        startLeaf = consumeSegment(beforeChain) ?: return null
    }

    return TextRange(startLeaf.textRange.startOffset, endOffset)
}

/** Includes the receiver when a suffix is a call or an indexed access. */
private fun consumeSegment(endLeaf: PsiElement): PsiElement? {
    var current = endLeaf
    while (true) {
        val type = current.node?.elementType ?: return null
        if (type in ATOM_TOKENS) {
            return current
        }
        val openType = CLOSING_TO_OPENING[type] ?: return null
        val openLeaf = findMatchingOpen(current, openType) ?: return null
        if (type == RescriptTokenTypes.RPAREN || type == RescriptTokenTypes.RBRACKET) {
            val prev = precedingCallable(openLeaf)
            if (prev != null) {
                current = prev
                continue
            }
        }
        return openLeaf
    }
}

/** A call or index cannot take its receiver from the preceding statement. */
private fun precedingCallable(open: PsiElement): PsiElement? {
    var prev = PsiTreeUtil.prevLeaf(open, true)
    while (prev != null && isWhitespace(prev)) {
        if (prev.textContains('\n') || prev.textContains('\r')) return null
        prev = PsiTreeUtil.prevLeaf(prev, true)
    }
    return prev?.takeIf { it.node?.elementType in CALLABLE_BEFORE_DELIM }
}

/**
 * At a line break require a visibly indented continuation. Keep a chain whose
 * later operators align with its first one. Never consume a blank line.
 */
private fun continuesReceiver(
    left: PsiElement,
    operator: PsiElement,
): Boolean {
    val text = operator.containingFile.viewProvider.contents
    val end = left.textRange.endOffset
    val start = operator.textRange.startOffset
    var newline = -1
    for (i in end until start) {
        if (text[i] == '\n') {
            if (newline >= 0) return false
            newline = i
        }
    }
    if (newline < 0) return true
    val previousLine = text.lastIndexOf('\n', end - 1) + 1
    var first = previousLine
    while (first < end && text[first].isWhitespace()) first++
    val indent = start - newline - 1
    val previousIndent = first - previousLine
    if (indent > previousIndent) return true
    val previousOperator = text[first] == '.' || text.startsWith("->", first) || text.startsWith("|>", first)
    return indent == previousIndent && previousOperator
}

/** Distinguishes an empty call such as f() from a missing receiver before a member key. */
private fun chainReceiver(operator: PsiElement): PsiElement? {
    val left = prevNonWhitespaceLeaf(operator) ?: return null
    if (!continuesReceiver(left, operator)) return null
    val type = left.node?.elementType ?: return null
    if (type !in ATOM_TOKENS && type !in CLOSING_TO_OPENING) return null
    if (type == RescriptTokenTypes.RPAREN) {
        val prev = prevNonWhitespaceLeaf(left) ?: return null
        if (prev.node?.elementType == RescriptTokenTypes.LPAREN && precedingCallable(prev) == null) return null
    }
    return left
}

/**
 * Tracks nested delimiter types while scanning backward. Refuse ambiguous ranges
 * in incomplete code so an expansion cannot swallow another declaration.
 *
 * @param closeLeaf last leaf of a call, index or delimited expression
 * @param openType opening token expected for [closeLeaf]
 * @return the matching opening leaf or null on malformed input
 */
private fun findMatchingOpen(
    closeLeaf: PsiElement,
    openType: IElementType,
): PsiElement? {
    val expected = ArrayDeque<IElementType>()
    expected.addLast(openType)
    var right = closeLeaf.node?.elementType ?: return null
    var leaf = PsiTreeUtil.prevLeaf(closeLeaf, true)
    while (leaf != null) {
        val type = leaf.node?.elementType ?: return null
        if (RescriptTokenTypes.TOP_LEVEL_KEYWORDS.contains(type)) return null
        if (type in CHAIN_TOKENS) {
            if (right !in CHAIN_TARGETS || chainReceiver(leaf) == null) return null
        }
        val opening = CLOSING_TO_OPENING[type]
        if (opening != null) {
            expected.addLast(opening)
        } else if (type in CLOSING_TO_OPENING.values) {
            if (type != expected.removeLast()) return null
            if (expected.isEmpty()) return leaf
        }
        if (!isWhitespace(leaf)) right = type
        leaf = PsiTreeUtil.prevLeaf(leaf, true)
    }
    return null
}

private fun prevNonWhitespaceLeaf(element: PsiElement): PsiElement? {
    var leaf = PsiTreeUtil.prevLeaf(element, true)
    while (leaf != null && isWhitespace(leaf)) {
        leaf = PsiTreeUtil.prevLeaf(leaf, true)
    }
    return leaf
}

private fun isWhitespace(element: PsiElement): Boolean {
    val type = element.node?.elementType
    return element is PsiWhiteSpace || type == TokenType.WHITE_SPACE || type == RescriptTokenTypes.EOL
}
