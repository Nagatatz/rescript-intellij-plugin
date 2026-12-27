package com.rescript.plugin.intention

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.rescript.plugin.lang.RescriptLexer
import com.rescript.plugin.lang.RescriptTokenTypes as T

/**
 * Decides how a UIDENT token at a given offset is being used in ReScript
 * source code: as a constructor invocation / arm pattern / module-qualified
 * tail, or as something else (JSX, type-position name, etc.) that the
 * variant-constructor rename must skip.
 *
 * The classifier is a pure tokeniser-only object so it can be unit-tested
 * exhaustively and re-used both from the intention's `isAvailable`
 * (single-file lookup) and from the project-wide finder (per-match
 * verdict). It deliberately does not consult the language server — this
 * is what `Shift+F6` already covers; the goal here is to give users a
 * working rename even when LSP is offline.
 */
object RescriptConstructorOccurrenceClassifier {
    /**
     * Classifies the UIDENT token covering [offset] in [source] and
     * returns the result. If [offset] does not land on a UIDENT, returns
     * [ConstructorOccurrenceKind.OTHER].
     *
     * @param source full source text of the ReScript file
     * @param offset 0-based offset within [source]
     */
    fun classifyAt(
        source: String,
        offset: Int,
    ): ConstructorOccurrenceKind {
        val tokens = lex(source)
        val index = tokens.indexOfFirst { offset >= it.start && offset < it.end }
        if (index < 0) return ConstructorOccurrenceKind.OTHER
        val token = tokens[index]
        if (token.type != T.UIDENT) return ConstructorOccurrenceKind.OTHER

        // Only the final name in a path can be a constructor. Check the entire path's context
        // before accepting even a qualified tail, e.g. `open M.Foo` and `module A = M.Foo`.
        val next = tokens.getOrNull(index + 1)?.type
        if (next == T.DOT) return ConstructorOccurrenceKind.OTHER
        var head = index
        while (head >= 2 && tokens[head - 1].type == T.DOT && tokens[head - 2].type == T.UIDENT) {
            head -= 2
        }
        val prev = tokens.getOrNull(head - 1)?.type
        if (prev == T.EQ && isModuleAssignment(tokens, head - 1)) return ConstructorOccurrenceKind.OTHER
        if (prev != null && prev != T.PIPE && prev !in EXPRESSION_STARTERS) return ConstructorOccurrenceKind.OTHER

        return when {
            head != index -> ConstructorOccurrenceKind.MODULE_QUALIFIED_TAIL
            prev == T.PIPE -> ConstructorOccurrenceKind.PATTERN
            else -> ConstructorOccurrenceKind.CONSTRUCTOR
        }
    }

    /**
     * Count variant arms introducing a name, ignoring uses in switch patterns and values.
     * This is a conservative check for duplicate declarations, not typed name resolution.
     *
     * @param source a matching file's source snapshot
     * @param name the constructor being renamed
     * @return the number of matching arms in type declarations
     */
    internal fun declarationCount(
        source: String,
        name: String,
    ): Int {
        val tokens = lex(source)
        var inType = false
        var count = 0
        for ((index, token) in tokens.withIndex()) {
            val previous = tokens.getOrNull(index - 1)?.type
            if (T.TOP_LEVEL_KEYWORDS.contains(token.type) || token.type == T.SWITCH) {
                inType = token.type == T.TYPE && previous != T.MODULE
            }
            if (inType && token.type == T.UIDENT &&
                (previous == T.EQ || previous == T.PIPE) &&
                tokens.getOrNull(index + 1)?.type != T.DOT &&
                source.substring(token.start, token.end) == name
            ) {
                count++
            }
        }
        return count
    }

    /**
     * Distinguish a module alias or functor application from a value binding.
     *
     * @param tokens significant tokens, without whitespace or comments
     * @param equals index of the assignment before the candidate path
     * @return true for a module binding, including one with a named signature
     */
    private fun isModuleAssignment(
        tokens: List<LexedToken>,
        equals: Int,
    ): Boolean {
        for (i in equals - 1 downTo 0) {
            when (tokens[i].type) {
                T.MODULE -> return true
                T.TYPE -> return tokens.getOrNull(i - 1)?.type == T.MODULE
                T.LET, T.EQ, T.LBRACE, T.RBRACE, T.SEMI -> return false
            }
        }
        return false
    }

    /**
     * Tokens that, when they immediately precede a 0-ary UIDENT, are a
     * reliable signal that the UIDENT is being used as a constructor in
     * expression position. Covers `let x = Foo`, `[Foo, Bar]`, `(Foo)`,
     * `f(Foo)` argument lists, `Foo |> g`, etc.
     */
    private val EXPRESSION_STARTERS: Set<IElementType> =
        setOf(
            T.EQ,
            T.COMMA,
            T.LPAREN,
            T.LBRACKET,
            T.LBRACE,
            T.ARROW,
            T.SEMI,
        )

    /**
     * Lightweight cache of one lexer hit — the classifier needs to walk
     * tokens by index to look at the previous / next non-trivia neighbours,
     * which the streaming `RescriptLexer` itself can't replay.
     */
    private data class LexedToken(
        val type: IElementType,
        val start: Int,
        val end: Int,
    )

    private fun lex(source: String): List<LexedToken> {
        val lexer = RescriptLexer()
        lexer.start(source)
        val out = mutableListOf<LexedToken>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            if (type != TokenType.WHITE_SPACE && type != T.EOL && !T.COMMENTS.contains(type)) {
                out.add(LexedToken(type, lexer.tokenStart, lexer.tokenEnd))
            }
            lexer.advance()
        }
        return out
    }
}
