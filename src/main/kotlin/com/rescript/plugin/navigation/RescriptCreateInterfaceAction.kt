package com.rescript.plugin.navigation

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.readAction
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.StandardFileSystems
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.platform.ide.progress.withBackgroundProgress
import com.intellij.platform.lsp.api.LspClient
import com.rescript.plugin.lsp.RescriptLanguageServer
import com.rescript.plugin.lsp.RescriptLspUtils
import com.rescript.plugin.util.RescriptCoroutineScopeService
import com.rescript.plugin.util.RescriptFileUtil
import com.rescript.plugin.util.RescriptSecurityUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.lsp4j.DocumentSymbolParams
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * An [AnAction] that shares cancellable interface generation with Signature Sync.
 * The language server writes the file. Only the expected sibling can be opened.
 */
class RescriptCreateInterfaceAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        createInterface(project, file)
    }

    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isEnabledAndVisible = file != null && RescriptFileUtil.isResFile(file)
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    companion object {
        private val LOG = logger<RescriptCreateInterfaceAction>()
        private const val REQUEST_TIMEOUT_MS = 10_000L

        /**
         * Checks that the same server can analyze this file before asking it to write.
         * A server still initializing its project can return a valid URI for an empty overwrite.
         *
         * @param project project owning the language server
         * @param file selected implementation
         * @param getClient resolves the client once after any overwrite confirmation
         * @return the background job, or null if the files are ineligible
         */
        internal fun createInterface(
            project: Project,
            file: VirtualFile,
            getClient: () -> LspClient? = { RescriptLspUtils.getServer(project) },
        ): Job? {
            // Bind the client and identifier under the read lock used to check the selected URL.
            // A later rename of the VirtualFile must never redirect the write to another sibling.
            val document by lazy { getClient()?.let { it to it.getDocumentIdentifier(file) } }
            return generate(
                project,
                file,
                isReady = { url ->
                    val checked = readAction { if (file.isValid && file.url == url) document else null }
                    checked?.let { (client, id) ->
                        client.sendRequest { it.textDocumentService.documentSymbol(DocumentSymbolParams(id)) }
                    } != null
                },
                request = {
                    document?.let { (client, id) ->
                        client.sendRequest { (it as RescriptLanguageServer).createInterface(id) }?.uri
                    }
                },
            )
        }

        /**
         * Confirms replacement on the EDT and queues the request outside any write action.
         *
         * @param project project whose lifetime bounds the request
         * @param file implementation to generate the interface from
         * @param isReady read-only probe for the original implementation URL
         * @param request suspending language server request returning the generated URI
         * @return the cancellable operation, or null if the files are ineligible
         */
        internal fun generate(
            project: Project,
            file: VirtualFile,
            isReady: suspend (String) -> Boolean,
            request: suspend () -> String?,
        ): Job? {
            if (project.isDisposed || !file.isValid || !RescriptFileUtil.isResFile(file)) return null
            val target = RescriptFileUtil.findInterfaceFile(file)
            if (hasUnsavedEdits(file, target)) {
                warn(project, "Save the implementation and interface before generating an interface file.")
                return null
            }

            val url = file.url
            val sourcePath = file.path
            val sourceStamp = file.modificationStamp
            val targetStamp = target?.modificationStamp
            val local = file.fileSystem.protocol == StandardFileSystems.FILE_PROTOCOL
            val path = if (local) Path.of("${sourcePath}i") else null

            fun sourceUnchanged(): Boolean =
                !project.isDisposed && file.isValid && file.url == url && file.modificationStamp == sourceStamp

            fun pairUnchanged(): Boolean =
                sourceUnchanged() && RescriptFileUtil.findInterfaceFile(file) == target &&
                    target?.modificationStamp == targetStamp && !hasUnsavedEdits(file, target)

            return project.service<RescriptCoroutineScopeService>().scope.launch {
                withBackgroundProgress(project, "Creating ReScript interface file") {
                    val response =
                        try {
                            // The VFS can lag external writes. Never infer absence from findChild alone.
                            val before = diskSnapshot(path)
                            if (path != null && !matchesSavedTarget(target, before)) {
                                warn(project, "The interface changed on disk. Refresh the project and try again.")
                                return@withBackgroundProgress
                            }
                            if (target != null) {
                                val approved =
                                    withContext(Dispatchers.EDT) {
                                        pairUnchanged() && confirmOverwrite(project, target)
                                    }
                                if (!approved) return@withBackgroundProgress
                            }

                            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                                if (!isReady(url)) return@withTimeoutOrNull null
                                // Neither the prompt nor the read-only probe authorizes a different file.
                                if (diskSnapshot(path) != before || !readAction { pairUnchanged() }) {
                                    return@withTimeoutOrNull null
                                }
                                request()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            LOG.debug("ReScript createInterface request failed", e)
                            null
                        }
                    if (response == null) {
                        warn(project, "Cannot generate the interface. Check for file changes or server errors.")
                        return@withBackgroundProgress
                    }
                    if (!matchesInterface(response, sourcePath)) return@withBackgroundProgress
                    // Avoid refreshing over edits made while the server was working.
                    val canRefresh =
                        readAction {
                            sourceUnchanged() && !hasUnsavedEdits(file, RescriptFileUtil.findInterfaceFile(file))
                        }
                    if (!canRefresh) return@withBackgroundProgress

                    // Refresh the trusted sibling URL, never a path supplied by the server.
                    val generated =
                        withContext(Dispatchers.IO) {
                            VirtualFileManager.getInstance().refreshAndFindFileByUrl("${url}i")
                        } ?: return@withBackgroundProgress
                    withContext(Dispatchers.EDT) {
                        if (!sourceUnchanged() || !generated.isValid) return@withContext
                        if (hasUnsavedEdits(file, generated)) return@withContext
                        if (!RescriptSecurityUtils.isWithinProject(project, generated)) return@withContext
                        FileEditorManager.getInstance(project).openFile(generated, true)
                    }
                }
            }
        }

        /**
         * @param project project owning the dialog
         * @param target existing interface that would be replaced
         * @return whether the user approved replacing this interface
         */
        private fun confirmOverwrite(
            project: Project,
            target: VirtualFile,
        ): Boolean =
            Messages.showYesNoDialog(
                project,
                "Overwrite '${target.name}'? This can expose private helpers and remove manual edits.",
                "Create Interface File",
                Messages.getQuestionIcon(),
            ) == Messages.YES

        /** Identifies a disk file, including edits that preserve its length and timestamp. */
        private data class DiskSnapshot(
            val key: Any?,
            val modified: FileTime,
            val content: List<Byte>,
        )

        /**
         * Compares the approved content with both VFS bytes and any open, saved document.
         * A file replaced before the first snapshot can still appear unchanged in the editor.
         */
        private suspend fun matchesSavedTarget(
            target: VirtualFile?,
            before: DiskSnapshot?,
        ): Boolean {
            if (target == null || before == null) return target == null && before == null
            val displayed =
                readAction { FileDocumentManager.getInstance().getCachedDocument(target)?.immutableCharSequence }
            return runInterruptible(Dispatchers.IO) {
                if (target.timeStamp != before.modified.toMillis()) return@runInterruptible false
                val bytes = target.contentsToByteArray()
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toList()
                if (digest != before.content) return@runInterruptible false
                if (displayed == null) return@runInterruptible true
                // Documents omit the byte order mark and normalize line separators.
                val saved = String(bytes, target.charset).removePrefix("\uFEFF")
                val text = saved.replace("\r\n", "\n").replace('\r', '\n')
                text.contentEquals(displayed)
            }
        }

        /**
         * Reads a local sibling independently of VFS caches, without refreshing over unsaved changes.
         * Only a missing file counts as absent. Other I/O failures abort the operation.
         */
        private suspend fun diskSnapshot(path: Path?): DiskSnapshot? {
            if (path == null) return null // Non-local virtual files have no backing NIO path.
            return runInterruptible(Dispatchers.IO) {
                val attributes =
                    try {
                        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    } catch (_: NoSuchFileException) {
                        return@runInterruptible null
                    }
                if (!attributes.isRegularFile) throw IOException("Expected a regular interface file")
                val digest = MessageDigest.getInstance("SHA-256")
                Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { stream ->
                    DigestInputStream(stream, digest).transferTo(OutputStream.nullOutputStream())
                }
                DiskSnapshot(attributes.fileKey(), attributes.lastModifiedTime(), digest.digest().toList())
            }
        }

        /**
         * @param source implementation read by the server
         * @param target interface overwritten by the server, if present
         * @return whether generation risks ignoring or overwriting editor changes
         */
        private fun hasUnsavedEdits(
            source: VirtualFile,
            target: VirtualFile?,
        ): Boolean {
            val manager = FileDocumentManager.getInstance()
            return manager.isFileModified(source) || (target != null && manager.isFileModified(target))
        }

        /**
         * @param response untrusted URI returned by the language server
         * @param sourcePath absolute VFS path of the selected .res file
         * @return whether the URI names its local .resi sibling
         */
        internal fun matchesInterface(
            response: String,
            sourcePath: String,
        ): Boolean {
            val uri =
                try {
                    URI(response)
                } catch (_: URISyntaxException) {
                    return false
                }
            // File URIs include a leading slash before Windows drive letters.
            return uri.scheme == "file" && uri.authority == null && uri.query == null && uri.fragment == null &&
                uri.path == "/${sourcePath.removePrefix("/")}i"
        }

        /**
         * @param project owning project
         * @param message user-facing explanation without paths or raw server errors
         */
        private fun warn(
            project: Project,
            message: String,
        ) {
            NotificationGroupManager
                .getInstance()
                .getNotificationGroup("ReScript")
                .createNotification(message, NotificationType.WARNING)
                .notify(project)
        }
    }
}
