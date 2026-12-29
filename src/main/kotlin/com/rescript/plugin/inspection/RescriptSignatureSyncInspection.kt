package com.rescript.plugin.inspection

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import com.rescript.plugin.lang.RescriptTokenTypes
import com.rescript.plugin.lang.psi.RescriptDeclarationPsiElement
import com.rescript.plugin.lang.psi.RescriptElementTypes
import com.rescript.plugin.lang.psi.RescriptFile
import com.rescript.plugin.navigation.RescriptCreateInterfaceAction
import com.rescript.plugin.util.RescriptFileUtil

/**
 * A [LocalInspectionTool] for public names missing from a paired implementation.
 * Implementation-only declarations are private. The compiler and LSP check types.
 */
class RescriptSignatureSyncInspection : LocalInspectionTool() {
    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
    ): PsiElementVisitor =
        object : PsiElementVisitor() {
            override fun visitFile(file: PsiFile) {
                if (file !is RescriptFile) return
                val source = file.virtualFile ?: return
                val target = RescriptFileUtil.findInterfaceFile(source) ?: return
                val signature = PsiManager.getInstance(file.project).findFile(target) as? RescriptFile ?: return

                val required = declarations(signature) ?: return
                if (required.isEmpty()) return
                val implemented = declarations(file) ?: return
                val missing = required - implemented
                if (missing.isEmpty()) return

                // A missing declaration has no source range. Do not blame a private helper.
                holder.registerProblem(
                    file,
                    "Missing implementation for interface declarations: ${missing.joinToString { it.second }}",
                    RegenerateInterfaceQuickFix(file.modificationStamp, signature.modificationStamp),
                )
            }
        }

    /** Names in one namespace cannot implement a signature entry in another. */
    private enum class Namespace {
        VALUE,
        TYPE,
        MODULE,
        MODULE_TYPE,
        EXCEPTION,
    }

    /**
     * Collects direct declarations from committed PSI, including unsaved editor changes.
     * Returns null if the lightweight parser cannot enumerate the exports reliably.
     */
    private fun declarations(file: RescriptFile): Set<Pair<Namespace, String>>? {
        val manager = PsiDocumentManager.getInstance(file.project)
        val document = manager.getCachedDocument(file)
        if (document != null && !manager.isCommitted(document)) return null
        if (PsiTreeUtil.hasErrorElements(file)) return null
        // A closing brace can end a declaration before its "and" continuation.
        if (file.node.findChildByType(RescriptTokenTypes.AND) != null) return null

        val names = linkedSetOf<Pair<Namespace, String>>()
        for (child in file.children) {
            val kind = child.node.elementType
            // Includes and PPX annotations can introduce names absent from the PSI.
            if (kind == RescriptElementTypes.INCLUDE_STATEMENT || kind == RescriptElementTypes.ANNOTATION) return null
            if (child !is RescriptDeclarationPsiElement) continue
            // The parser models a recursive group as one declaration.
            if (child.node.findChildByType(RescriptTokenTypes.AND) != null) return null
            if (isModuleConstraint(child)) continue
            val name = child.getDeclarationName()
            if (name.startsWith('(')) return null
            // The parser gives modules and module types the same declaration kind.
            val namespace =
                when (kind) {
                    RescriptElementTypes.LET_DECLARATION, RescriptElementTypes.EXTERNAL_DECLARATION -> {
                        Namespace.VALUE
                    }

                    RescriptElementTypes.TYPE_DECLARATION -> {
                        Namespace.TYPE
                    }

                    RescriptElementTypes.EXCEPTION_DECLARATION -> {
                        Namespace.EXCEPTION
                    }

                    RescriptElementTypes.MODULE_DECLARATION -> {
                        val isType = child.node.findChildByType(RescriptTokenTypes.TYPE) != null
                        if (isType) Namespace.MODULE_TYPE else Namespace.MODULE
                    }

                    else -> {
                        continue
                    }
                }
            // The lexer keeps both delimiters in an escaped identifier.
            names.add(namespace to name.removeSurrounding("\\\"", "\""))
        }
        return names
    }

    /**
     * The parser can split "with type t" into a module ending in "with" and a
     * top-level type node. Only the latter node belongs to the constraint.
     */
    private fun isModuleConstraint(declaration: RescriptDeclarationPsiElement): Boolean {
        val kind = declaration.node.elementType
        if (kind != RescriptElementTypes.TYPE_DECLARATION && kind != RescriptElementTypes.MODULE_DECLARATION) {
            return false
        }
        var leaf = PsiTreeUtil.prevLeaf(declaration, true)
        while (leaf != null) {
            val type = leaf.node.elementType
            if (leaf !is PsiWhiteSpace && type != RescriptTokenTypes.EOL && type !in RescriptTokenTypes.COMMENTS) {
                return type == RescriptTokenTypes.WITH
            }
            leaf = PsiTreeUtil.prevLeaf(leaf, true)
        }
        return false
    }

    /** A [LocalQuickFix] that delegates to the same confirmed operation as Create Interface File. */
    private class RegenerateInterfaceQuickFix(
        private val sourceStamp: Long,
        private val signatureStamp: Long,
    ) : LocalQuickFix {
        override fun getFamilyName(): String = "Regenerate interface file"

        override fun startInWriteAction(): Boolean = false

        override fun applyFix(
            project: Project,
            descriptor: ProblemDescriptor,
        ) {
            val file = descriptor.psiElement?.containingFile ?: return
            val source = file.virtualFile ?: return
            val target = RescriptFileUtil.findInterfaceFile(source) ?: return
            val signature = PsiManager.getInstance(project).findFile(target) ?: return
            if (file.modificationStamp != sourceStamp || signature.modificationStamp != signatureStamp) return
            RescriptCreateInterfaceAction.createInterface(project, source)
        }
    }
}
