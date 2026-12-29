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
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.platform.ide.progress.withBackgroundProgress
import com.rescript.plugin.lsp.RescriptLanguageServer
import com.rescript.plugin.lsp.RescriptLspUtils
import com.rescript.plugin.util.RescriptCoroutineScopeService
import com.rescript.plugin.util.RescriptFileUtil
import com.rescript.plugin.util.RescriptSecurityUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.lsp4j.DocumentSymbolParams
import java.net.URI
import java.net.URISyntaxException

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
         * @return the background job, or null when the user declined generation
         */
        internal fun createInterface(
            project: Project,
            file: VirtualFile,
        ): Job? {
            val server by lazy { RescriptLspUtils.getServer(project) }
            return generate(
                project,
                file,
                isReady = {
                    server?.let { client ->
                        val params = DocumentSymbolParams(client.getDocumentIdentifier(file))
                        client.sendRequest { it.textDocumentService.documentSymbol(params) }
                    } != null
                },
                request = {
                    server?.let { client ->
                        val id = client.getDocumentIdentifier(file)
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
         * @param isReady read-only probe for a working analyzer
         * @param request suspending language server request returning the generated URI
         * @return the cancellable operation, or null if generation was declined
         */
        internal fun generate(
            project: Project,
            file: VirtualFile,
            isReady: suspend () -> Boolean,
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

            fun sourceUnchanged(): Boolean =
                !project.isDisposed && file.isValid && file.url == url && file.modificationStamp == sourceStamp

            if (target != null) {
                val answer =
                    Messages.showYesNoDialog(
                        project,
                        "Overwrite '${target.name}'? This can expose private helpers and remove manual edits.",
                        "Create Interface File",
                        Messages.getQuestionIcon(),
                    )
                if (answer != Messages.YES) return null
            }

            if (project.isDisposed) return null
            return project.service<RescriptCoroutineScopeService>().scope.launch {
                withBackgroundProgress(project, "Creating ReScript interface file") {
                    val response =
                        try {
                            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                                if (!isReady()) return@withTimeoutOrNull null
                                // Recheck after both the modal dialog and the asynchronous probe.
                                val unchanged =
                                    readAction {
                                        sourceUnchanged() && RescriptFileUtil.findInterfaceFile(file) == target &&
                                            target?.modificationStamp == targetStamp && !hasUnsavedEdits(file, target)
                                    }
                                if (unchanged) request() else null
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            LOG.debug("ReScript createInterface request failed", e)
                            null
                        }
                    if (response == null) {
                        warn(project, "Cannot generate the interface. Check the Language Server and build output.")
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
