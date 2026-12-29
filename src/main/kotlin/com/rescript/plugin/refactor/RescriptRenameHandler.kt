package com.rescript.plugin.refactor

import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.platform.lsp.api.LspClient
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.refactoring.rename.RenameHandler
import com.rescript.plugin.lsp.RescriptLspUtils
import com.rescript.plugin.util.RescriptFileUtil
import com.rescript.plugin.util.RescriptOffsetUtils
import com.rescript.plugin.util.RescriptSecurityUtils
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either

/**
 * Handles rename refactoring for ReScript files via LSP textDocument/rename.
 *
 * Intercepts Shift+F6 on .res/.resi files, sends the rename request
 * to the language server, and applies the returned WorkspaceEdit.
 */
class RescriptRenameHandler : RenameHandler {
    override fun isAvailableOnDataContext(dataContext: DataContext): Boolean {
        val file = CommonDataKeys.PSI_FILE.getData(dataContext) ?: return false
        val editor = CommonDataKeys.EDITOR.getData(dataContext) ?: return false
        val extension = file.virtualFile?.extension ?: return false
        if (extension !in RescriptFileUtil.RESCRIPT_EXTENSIONS) return false

        // Check that cursor is on an identifier-like character
        val offset = editor.caretModel.offset
        val text = editor.document.text
        if (offset >= text.length && (offset == 0 || !isIdentifierChar(text[offset - 1]))) return false
        val onIdent =
            (offset < text.length && isIdentifierChar(text[offset])) ||
                (offset > 0 && isIdentifierChar(text[offset - 1]))
        return onIdent
    }

    override fun isRenaming(dataContext: DataContext): Boolean = isAvailableOnDataContext(dataContext)

    override fun invoke(
        project: Project,
        editor: Editor?,
        file: PsiFile?,
        dataContext: DataContext?,
    ) {
        if (editor == null || file == null) return
        val virtualFile = file.virtualFile ?: return

        val lspServer = RescriptLspUtils.getServer(project)
        if (lspServer == null) {
            Messages.showErrorDialog(
                project,
                "ReScript Language Server is not running. " +
                    "Ensure @rescript/language-server is installed (npm install @rescript/language-server) " +
                    "and check Settings > Languages & Frameworks > ReScript for server configuration.",
                "Rename Unavailable",
            )
            return
        }

        val offset = editor.caretModel.offset
        val position = RescriptOffsetUtils.offsetToPosition(editor.document, offset)
        val textDocId = lspServer.getDocumentIdentifier(virtualFile)

        // Try prepareRename first to check feasibility and get current name
        val currentName = prepareRename(lspServer, textDocId, position, editor, offset)
        if (currentName == null) {
            Messages.showInfoMessage(
                project,
                "Cannot rename the element at the current cursor position. " +
                    "Place the cursor on an identifier (variable, function, type, or module name) and try again.",
                "Rename",
            )
            return
        }

        // Show rename dialog
        val newName =
            Messages.showInputDialog(
                project,
                "Enter new name:",
                "Rename",
                null,
                currentName,
                null,
            )
        if (newName.isNullOrBlank() || newName == currentName) return

        // Send textDocument/rename
        val renameParams = RenameParams(textDocId, position, newName)
        val workspaceEdit =
            try {
                lspServer.sendRequestSync(TIMEOUT_MS) { server ->
                    server.textDocumentService.rename(renameParams)
                }
            } catch (e: Exception) {
                LOG.warn("LSP rename request failed", e)
                Messages.showErrorDialog(
                    project,
                    "Rename failed: ${e.message}. " +
                        "Check that the ReScript project builds successfully and the language server is responding.",
                    "Rename Error",
                )
                return
            }

        if (workspaceEdit == null) {
            Messages.showInfoMessage(project, "No changes returned from language server.", "Rename")
            return
        }

        // Apply WorkspaceEdit
        applyWorkspaceEdit(project, workspaceEdit)
    }

    override fun invoke(
        project: Project,
        elements: Array<out PsiElement>,
        dataContext: DataContext?,
    ) {
        // Not used for LSP-based rename
    }

    /**
     * Sends textDocument/prepareRename to check if rename is possible.
     * Returns the current name at the position, or null if rename is not possible.
     * Falls back to extracting the word at cursor if prepareRename is unsupported.
     */
    private fun prepareRename(
        server: LspClient,
        textDocId: TextDocumentIdentifier,
        position: Position,
        editor: Editor,
        offset: Int,
    ): String? =
        try {
            val params = PrepareRenameParams(textDocId, position)
            val result =
                server.sendRequestSync(TIMEOUT_MS) { s ->
                    s.textDocumentService.prepareRename(params)
                }
            when {
                result == null -> null
                result.isLeft -> extractWordAt(editor, offset)
                result.isSecond -> result.second.placeholder
                result.isThird -> extractWordAt(editor, offset)
                else -> null
            }
        } catch (e: Exception) {
            // prepareRename may not be supported — fall back to word extraction
            LOG.info("prepareRename not supported or failed, falling back to word extraction", e)
            extractWordAt(editor, offset)
        }

    /** Extract the identifier word at the given offset. */
    private fun extractWordAt(
        editor: Editor,
        offset: Int,
    ): String? = extractWordFromText(editor.document.text, offset)

    companion object {
        private val LOG = logger<RescriptRenameHandler>()
        private const val TIMEOUT_MS = 10_000

        /**
         * Checks whether a character is valid within a ReScript identifier.
         *
         * @param ch the character to test
         * @return true if the character is alphanumeric, underscore, dollar sign, or prime (')
         */
        internal fun isIdentifierChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_' || ch == '$' || ch == '\''

        /**
         * Extracts the identifier word surrounding the given offset in a text string.
         * Expands left and right from the offset while characters match [isIdentifierChar].
         *
         * @param text the source text to search within
         * @param offset the cursor position (0-based)
         * @return the extracted identifier, or null if no identifier is found at the offset
         */
        internal fun extractWordFromText(
            text: String,
            offset: Int,
        ): String? {
            if (offset >= text.length && offset == 0) return null

            var start = offset
            var end = offset

            // Expand left
            while (start > 0 && isIdentifierChar(text[start - 1])) start--
            // Expand right
            while (end < text.length && isIdentifierChar(text[end])) end++

            if (start == end) return null
            return text.substring(start, end)
        }
    }

    // ── WorkspaceEdit application ──────────────────────────────────────

    /**
     * Normalizes a [WorkspaceEdit] into a `uri -> edits` map, supporting both
     * the legacy `changes` map and the LSP-preferred `documentChanges` form.
     *
     * `rescript-language-server` (and many servers) may return either shape
     * depending on client capabilities; reading only `changes` silently drops
     * the rename when the server chose `documentChanges`.
     *
     * @param edit the workspace edit returned by textDocument/rename
     * @return a uri-to-edits map, or null when the edit carries no textual edits
     */
    internal fun collectEdits(edit: WorkspaceEdit): Map<String, List<TextEdit>>? {
        edit.changes?.takeIf { it.isNotEmpty() }?.let { return it }

        val documentChanges = edit.documentChanges ?: return null
        val result = LinkedHashMap<String, MutableList<TextEdit>>()
        for (change in documentChanges) {
            // Left = TextDocumentEdit (textual edits); Right = ResourceOperation
            // (create/rename/delete file), which symbol rename does not produce.
            if (change.isLeft) {
                val documentEdit = change.left
                val uri = documentEdit.textDocument?.uri ?: continue
                // Older IDEs supply TextEdit directly. LSP4J 1.x wraps each edit in Either.
                // Reject the entire rename if a snippet cannot be applied as plain text.
                val edits: List<*> = documentEdit.edits ?: continue
                for (entry in edits) {
                    val editText = plainTextEdit(entry) ?: return null
                    result.getOrPut(uri) { mutableListOf() }.add(editText)
                }
            }
        }
        return result.ifEmpty { null }
    }

    internal fun plainTextEdit(entry: Any?): TextEdit? =
        when (entry) {
            is TextEdit -> entry
            is Either<*, *> -> entry.left as? TextEdit
            else -> null
        }

    private fun applyWorkspaceEdit(
        project: Project,
        edit: WorkspaceEdit,
    ) {
        val changes: Map<String, List<TextEdit>> = collectEdits(edit) ?: return

        WriteCommandAction.runWriteCommandAction(project, "ReScript Rename", null, {
            val fileDocManager = FileDocumentManager.getInstance()
            val modifiedDocuments = mutableSetOf<Document>()

            for ((uriString, textEdits) in changes) {
                val vfsUrl = RescriptLspUtils.lspUriToVfsUrl(uriString)
                val virtualFile = VirtualFileManager.getInstance().findFileByUrl(vfsUrl)
                if (virtualFile == null) {
                    LOG.warn("Could not find file for URI: $uriString")
                    continue
                }
                // Guard against a malicious or compromised LSP server returning
                // file URIs outside the project (e.g. /etc/hosts, ~/.ssh/...).
                if (!RescriptSecurityUtils.isWithinProject(project, virtualFile)) {
                    LOG.warn("Rejected LSP rename edit outside project scope: $uriString")
                    continue
                }

                val document = fileDocManager.getDocument(virtualFile)
                if (document == null) {
                    LOG.warn("Could not get document for file: ${virtualFile.path}")
                    continue
                }

                // Apply edits in reverse order to preserve offsets
                val sortedEdits =
                    textEdits.sortedWith(
                        compareByDescending<TextEdit> { it.range.start.line }
                            .thenByDescending { it.range.start.character },
                    )

                for (textEdit in sortedEdits) {
                    val startOffset = RescriptOffsetUtils.positionToOffset(document, textEdit.range.start)
                    val endOffset = RescriptOffsetUtils.positionToOffset(document, textEdit.range.end)
                    // Defense-in-depth against malformed server ranges: require a
                    // non-negative, non-inverted range within the document. A single
                    // out-of-range edit must not throw and abort the whole rename.
                    if (startOffset in 0..endOffset && endOffset <= document.textLength) {
                        document.replaceString(startOffset, endOffset, textEdit.newText)
                    }
                }

                modifiedDocuments.add(document)
            }

            for (doc in modifiedDocuments) {
                fileDocManager.saveDocument(doc)
            }
        })
    }
}
