package com.rescript.plugin.inspection

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import com.rescript.plugin.lang.RescriptTokenScanner
import com.rescript.plugin.lang.psi.RescriptFile
import com.rescript.plugin.util.RescriptCompilerVersion
import com.rescript.plugin.util.RescriptPaths
import com.rescript.plugin.lang.RescriptTokenTypes as T

/**
 * A [LocalInspectionTool] for APIs removed from the bundled ReScript 13 runtime.
 * Only offers edits for known equivalents, leaving other migrations to the developer.
 */
class RescriptV13MigrationInspection : LocalInspectionTool() {
    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
    ): PsiElementVisitor =
        object : PsiElementVisitor() {
            override fun visitFile(file: PsiFile) {
                if (file !is RescriptFile) return
                val source = file.virtualFile ?: return
                if (!RescriptCompilerVersion.isV13OrLater(source)) return
                val text = file.text
                val belt = "Belt" in text && declaresBelt(source)
                for (issue in issues(text, belt)) {
                    val element = file.findElementAt(issue.offset) ?: continue
                    if (issue.replacement == null) {
                        holder.registerProblem(element, issue.message)
                    } else {
                        holder.registerProblem(element, issue.message, MigrateFix(issue, file.modificationStamp))
                    }
                }
            }
        }

    /** Belt is still supported when explicitly listed in the closest project's dependencies. */
    private fun declaresBelt(source: VirtualFile): Boolean {
        val config = RescriptCompilerVersion.nearest(source, RescriptPaths.RESCRIPT_JSON) ?: return false
        val json = RescriptCompilerVersion.readObject(config) ?: return true
        return listOf("dependencies", "dev-dependencies", "bs-dependencies", "bs-dev-dependencies").any { key ->
            val deps = json.get(key) ?: return@any false
            deps.isJsonArray &&
                deps.asJsonArray.any { dep ->
                    val name = if (dep.isJsonObject) dep.asJsonObject.get("name") else dep
                    name != null && name.isJsonPrimitive && name.asString == "@rescript/belt"
                }
        }
    }

    /** A source range and an optional exact substitution, never a blanket namespace rewrite. */
    internal data class Issue(
        val offset: Int,
        val original: String,
        val message: String,
        val replacement: String? = null,
    )

    /** Refuses stale edits and replaces exactly the inspected expression in a single undo step. */
    private class MigrateFix(
        private val issue: Issue,
        private val stamp: Long,
    ) : LocalQuickFix {
        override fun getFamilyName(): String = "Migrate to ReScript 13"

        override fun getName(): String = "Replace ${issue.original} with ${issue.replacement}"

        override fun applyFix(
            project: Project,
            descriptor: ProblemDescriptor,
        ) {
            val element = descriptor.psiElement ?: return
            val file = element.containingFile ?: return
            if (file.modificationStamp != stamp || element.textRange.startOffset != issue.offset) return
            val document = file.viewProvider.document ?: return
            if (document.text != file.text || !document.text.startsWith(issue.original, issue.offset)) return
            document.replaceString(issue.offset, issue.offset + issue.original.length, issue.replacement ?: return)
        }
    }

    /** Token-aware matching keeps comments, template text and strings out of migration results. */
    companion object {
        // Match only the simple console aliases with the same type and argument order.
        private val logging = Regex("""Js\.log(?:[2-4]|Many)?(?![\w$'])""")
        private val beltApi = Regex("""Belt\.(?:Array|List)\.(?:map|length|get)(?![\w$'])""")
        private val extension = Regex("""%(re|debugger)(?![\w$'])""")

        // Do not reinterpret escaped payloads, interpolation, arbitrary flags or embedded slashes.
        private val simpleRegex = Regex("""%re\((["`])(/[\w .^$-]+/[gimsuy]*)\1\)""")
        private val expressionStarts = setOf(T.EQ, T.ARROW, T.LPAREN, T.COMMA, T.LBRACE, T.LBRACKET, T.SEMI)

        /**
         * @param text complete ReScript source
         * @param beltDeclared whether the independent Belt package is in scope
         * @return migrations for unqualified references outside obvious shadowing declarations
         */
        internal fun issues(
            text: String,
            beltDeclared: Boolean,
        ): List<Issue> {
            if ("Js" !in text && "Belt" !in text && "%" !in text) return emptyList()
            val tokens = RescriptTokenScanner.tokenize(text)
            val localModules = mutableSetOf<String>()
            val candidates = mutableListOf<Issue>()
            var skipUntil = 0
            for ((index, token) in tokens.withIndex()) {
                val start = token.start
                if (start < skipUntil) continue
                val previous = tokens.getOrNull(index - 1)?.type
                val expressionStart = previous == null || previous in expressionStarts
                if (token.type == T.SLASH && expressionStart) {
                    // The shared lexer treats regexp bodies as ordinary tokens.
                    skipUntil = regexpEnd(text, start)
                } else if (token.type == T.UIDENT && previous == T.MODULE) {
                    localModules.add(token.text)
                } else if (token.type == T.UIDENT && previous != T.DOT &&
                    (text.getOrNull(token.end) == '.' || previous == T.OPEN || previous == T.INCLUDE)
                ) {
                    if (token.text == "Js") {
                        val call = logging.matchAt(text, start)?.value
                        val target = call?.replaceFirst("Js.", "Console.")
                        candidates += Issue(start, call ?: "Js", "ReScript 13 removed the Js namespace", target)
                    } else if (token.text == "Belt" && !beltDeclared) {
                        val call = beltApi.matchAt(text, start)?.value
                        candidates +=
                            Issue(
                                start,
                                call ?: "Belt",
                                "ReScript 13 requires @rescript/belt in rescript.json dependencies or a stdlib API",
                                call?.removePrefix("Belt."),
                            )
                    }
                } else if (token.type == T.PERCENT && expressionStart) {
                    val name = extension.matchAt(text, start)?.value
                    if (name == "%re") {
                        val literal = simpleRegex.matchAt(text, start)
                        val replacement =
                            literal?.groupValues?.get(2)?.takeIf {
                                val flags = it.substringAfterLast('/')
                                flags.length == flags.toSet().size
                            }
                        candidates +=
                            Issue(
                                start,
                                literal?.value ?: name,
                                "ReScript 13 uses regexp literals instead of %re",
                                replacement,
                            )
                    } else if (name == "%debugger") {
                        val original = if (text.startsWith("%debugger()", start)) "%debugger()" else name
                        val extraArgs = original == name && tokens.getOrNull(index + 2)?.type == T.LPAREN
                        candidates +=
                            Issue(
                                start,
                                original,
                                "ReScript 13 replaced %debugger with debugger()",
                                if (extraArgs) null else "debugger()",
                            )
                    }
                }
            }
            return candidates
                .filterNot { it.original.substringBefore('.') in localModules }
                .map { if (it.replacement?.substringBefore('.') in localModules) it.copy(replacement = null) else it }
        }

        /**
         * @param text source containing a potential regexp literal
         * @param start opening slash offset at an expression boundary
         * @return first offset after the regexp body or at the next line for incomplete expressions
         */
        private fun regexpEnd(
            text: String,
            start: Int,
        ): Int {
            var pos = start + 1
            var inClass = false
            while (pos < text.length) {
                when (text[pos++]) {
                    '\\' -> pos++
                    '[' -> inClass = true
                    ']' -> inClass = false
                    '/' -> if (!inClass) return pos
                    '\n', '\r' -> return pos
                }
            }
            return pos
        }
    }
}
