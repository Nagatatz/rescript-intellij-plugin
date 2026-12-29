package com.rescript.plugin.inspection

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet
import com.intellij.psi.util.PsiTreeUtil
import com.rescript.plugin.lang.RescriptTokenTypes
import com.rescript.plugin.lang.psi.RescriptElementTypes
import com.rescript.plugin.lang.psi.RescriptFile
import com.rescript.plugin.lang.psi.RescriptPsiUtils
import com.rescript.plugin.util.RescriptFileUtil

/**
 * Reports explicit top-level exports in a `.resi` file with no matching implementation.
 * Implementation-only declarations are private. The compiler and language server check types.
 */
class RescriptSignatureSyncInspection : LocalInspectionTool() {
    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
    ): PsiElementVisitor =
        object : PsiElementVisitor() {
            override fun visitFile(file: PsiFile) {
                if (file !is RescriptFile) return
                val signature = file.virtualFile ?: return
                if (!RescriptFileUtil.isResiFile(signature)) return
                val source = RescriptFileUtil.findCounterpartFile(signature) ?: return
                val implementation = PsiManager.getInstance(file.project).findFile(source) as? RescriptFile ?: return

                // Both PSI trees must describe the current editor buffers, including unsaved edits.
                val documents = PsiDocumentManager.getInstance(file.project)
                for (psi in listOf(file, implementation)) {
                    val document = documents.getCachedDocument(psi)
                    if (document != null && !documents.isCommitted(document)) return
                    if (PsiTreeUtil.hasErrorElements(psi)) return
                }

                val implemented = declarations(implementation) ?: return
                val exported = declarations(file) ?: return
                val files = FileDocumentManager.getInstance()
                val canRegenerate = isOnTheFly && !files.isFileModified(signature) && !files.isFileModified(source)
                for ((key, identifier) in exported) {
                    if (key in implemented) continue
                    val message = "No matching implementation of '${identifier.text}' in ${source.name}"
                    if (canRegenerate) {
                        holder.registerProblem(
                            identifier,
                            message,
                            RegenerateInterfaceQuickFix(signature.modificationStamp, source.modificationStamp),
                        )
                    } else {
                        holder.registerProblem(identifier, message)
                    }
                }
            }
        }

    /**
     * Keep separate namespaces for types, modules and values. A `let` and an `external`
     * can implement the same value. Includes and recursive groups can introduce names
     * that the lightweight parser does not expose, so leave those files to the compiler.
     */
    private fun declarations(file: PsiFile): Map<Pair<IElementType, String>, PsiElement>? {
        val result = mutableMapOf<Pair<IElementType, String>, PsiElement>()
        for (child in file.children) {
            val node = child.node ?: continue
            val type = node.elementType
            if (type == RescriptElementTypes.INCLUDE_STATEMENT) return null
            if (type !in RescriptPsiUtils.NAVIGABLE_TYPES) continue
            if (node.findChildByType(RescriptTokenTypes.AND) != null) return null
            val moduleType =
                type == RescriptElementTypes.MODULE_DECLARATION &&
                    node.findChildByType(RescriptTokenTypes.TYPE) != null
            val kind =
                when {
                    type in RescriptPsiUtils.BINDING_TYPES -> RescriptElementTypes.LET_DECLARATION
                    moduleType -> RescriptTokenTypes.TYPE
                    else -> type
                }
            val identifier = node.findChildByType(IDENTIFIERS)?.psi ?: continue
            if (identifier.text == "_") continue
            val name = identifier.text.removeSurrounding("\\\"", "\"")
            result[kind to name] = identifier
        }
        return result
    }

    companion object {
        private val IDENTIFIERS =
            TokenSet.create(RescriptTokenTypes.LIDENT, RescriptTokenTypes.UIDENT, RescriptTokenTypes.UNDERSCORE)
    }

    /**
     * Delegate to the registered Create Interface action for overwrite confirmation and
     * cancellable background execution. Decline stale fixes and protect unsaved buffers.
     */
    private class RegenerateInterfaceQuickFix(
        private val signatureStamp: Long,
        private val sourceStamp: Long,
    ) : LocalQuickFix {
        override fun getFamilyName(): String = "Regenerate interface file"

        override fun startInWriteAction(): Boolean = false

        override fun applyFix(
            project: Project,
            descriptor: ProblemDescriptor,
        ) {
            if (project.isDisposed) return
            val signature = descriptor.psiElement?.containingFile?.virtualFile ?: return
            if (!signature.isValid || !RescriptFileUtil.isResiFile(signature)) return
            val source = RescriptFileUtil.findCounterpartFile(signature) ?: return
            if (signature.modificationStamp != signatureStamp || source.modificationStamp != sourceStamp) return
            val files = FileDocumentManager.getInstance()
            if (files.isFileModified(signature) || files.isFileModified(source)) return

            val action = ActionManager.getInstance().getAction("ReScript.CreateInterface") ?: return
            val context =
                SimpleDataContext
                    .builder()
                    .add(CommonDataKeys.PROJECT, project)
                    .add(CommonDataKeys.VIRTUAL_FILE, source)
                    .build()
            val event = AnActionEvent.createEvent(action, context, null, ActionPlaces.UNKNOWN, ActionUiKind.NONE, null)
            ActionUtil.performAction(action, event)
        }
    }
}
