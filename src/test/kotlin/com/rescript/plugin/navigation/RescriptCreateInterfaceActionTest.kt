package com.rescript.plugin.navigation

import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.intellij.testFramework.runInEdtAndWait
import com.rescript.plugin.IntelliJPlatformExtension
import com.rescript.plugin.lsp.RescriptLanguageServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** Tests the Create Interface action and the generation path shared with Signature Sync. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptCreateInterfaceActionTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project

    private val action = RescriptCreateInterfaceAction()

    @Test
    fun testEnabledForResFile() {
        val resFile = myFixture.addFileToProject("Foo.res", "let x = 1")
        val event = createEvent(resFile.virtualFile)

        action.update(event)

        assertTrue(event.presentation.isEnabledAndVisible)
    }

    @Test
    fun testDisabledForResiFile() {
        val resiFile = myFixture.addFileToProject("Foo.resi", "let x: int")
        val event = createEvent(resiFile.virtualFile)

        action.update(event)

        assertFalse(event.presentation.isEnabledAndVisible)
    }

    @Test
    fun testDisabledForNonRescriptFile() {
        val txtFile = myFixture.addFileToProject("test.txt", "hello")
        val event = createEvent(txtFile.virtualFile)

        action.update(event)

        assertFalse(event.presentation.isEnabledAndVisible)
    }

    @Test
    fun testDisabledWhenNoFile() {
        val event = createEvent(null)

        action.update(event)

        assertFalse(event.presentation.isEnabledAndVisible)
    }

    @Test
    fun testActionUpdateThreadIsBgt() {
        assertEquals(ActionUpdateThread.BGT, action.actionUpdateThread)
    }

    @Test
    fun `action asks before overwriting and respects refusal`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1")
        val signature = myFixture.addFileToProject("Foo.resi", "let old: int")
        val prompted = CompletableFuture<Boolean>()
        TestDialogManager.setTestDialog(
            TestDialog {
                prompted.complete(true)
                Messages.NO
            },
            myFixture.testRootDisposable,
        )
        action.actionPerformed(createEvent(source.virtualFile))
        assertTrue(PlatformTestUtil.waitForFuture(prompted, 10_000))
        assertEquals("let old: int", signature.text)
    }

    private fun awaitCompletion(job: Job) {
        val finished = CompletableFuture<Unit>()
        job.invokeOnCompletion { finished.complete(Unit) }
        PlatformTestUtil.waitForFuture(finished, 10_000)
    }

    @Test
    fun `the approved sibling opens on a successful response`() {
        // Create the pair under the project root used by the action's project boundary check.
        val directory = VfsTestUtil.createDir(checkNotNull(project.guessProjectDir()), "sync-${UUID.randomUUID()}")
        try {
            val source = VfsTestUtil.createFile(directory, "Foo.res", "let x = 1")
            val target = VfsTestUtil.createFile(directory, "Foo.resi", "let x: int")
            val response = URI("file", null, "/${target.path.removePrefix("/")}", null).toASCIIString()
            TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
            val job = RescriptCreateInterfaceAction.generate(project, source, { true }) { response }
            awaitCompletion(checkNotNull(job))
            assertFalse(job.isCancelled)
            assertTrue(FileEditorManager.getInstance(project).isFileOpen(target))
        } finally {
            VfsTestUtil.deleteFile(directory)
        }
    }

    @Test
    fun `an approved local sibling is generated but not opened outside the project`(
        @TempDir root: Path,
    ) {
        val path = Files.writeString(root.resolve("Foo.resi"), "let x: int")
        val source = localSource(root)
        val target = checkNotNull(source.parent.findChild("Foo.resi"))
        val approved = CompletableFuture<Unit>()
        val requested = CompletableFuture<Unit>()
        TestDialogManager.setTestDialog(
            TestDialog {
                approved.complete(Unit)
                Messages.YES
            },
            myFixture.testRootDisposable,
        )
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                requested.complete(Unit)
                Files.writeString(path, "let generated: int")
                path.toUri().toASCIIString()
            }
        awaitCompletion(checkNotNull(job))
        assertFalse(job.isCancelled)
        assertTrue(approved.isDone, "Existing file must trigger confirmation")
        assertTrue(requested.isDone, "Unchanged approved file must allow generation")
        assertEquals("let generated: int", Files.readString(path))
        assertFalse(FileEditorManager.getInstance(project).isFileOpen(target))
    }

    private fun localSource(root: Path): VirtualFile {
        val source = Files.writeString(root.resolve("Foo.res"), "let x = 1")
        val file = checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source))
        file.parent.refresh(false, true)
        return file
    }

    private fun testClient(
        server: RescriptLanguageServer,
        beforeSend: (Int) -> Unit = {},
    ): LspClient {
        var requests = 0
        return Mockito.mock(LspClient::class.java) { call ->
            when (call.method.name) {
                "getDocumentIdentifier" -> {
                    val file = call.getArgument<VirtualFile>(0)
                    TextDocumentIdentifier(file.toNioPath().toUri().toASCIIString())
                }

                "sendRequest" -> {
                    beforeSend(++requests)
                    val send = call.getArgument<(LanguageServer) -> CompletableFuture<*>>(0)
                    send(server).getNow(null)
                }

                else -> {
                    Mockito.RETURNS_DEFAULTS.answer(call)
                }
            }
        }
    }

    @Test
    fun `null and exceptional symbol probes never send createInterface`(
        @TempDir root: Path,
    ) {
        val path = Files.writeString(root.resolve("Foo.resi"), "let manual: int")
        val source = localSource(root)
        val id = TextDocumentIdentifier(source.toNioPath().toUri().toASCIIString())
        val symbols = Mockito.mock(TextDocumentService::class.java)
        val server = Mockito.mock(RescriptLanguageServer::class.java)
        Mockito.`when`(server.textDocumentService).thenReturn(symbols)
        Mockito
            .`when`(symbols.documentSymbol(DocumentSymbolParams(id)))
            .thenReturn(CompletableFuture.completedFuture(null))
            .thenThrow(IllegalStateException("Analyzer unavailable"))
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val client = testClient(server)
        repeat(2) {
            val job = RescriptCreateInterfaceAction.createInterface(project, source) { client }
            awaitCompletion(checkNotNull(job))
        }
        Mockito.verify(symbols, Mockito.times(2)).documentSymbol(DocumentSymbolParams(id))
        Mockito.verify(server, Mockito.never()).createInterface(id)
        assertEquals("let manual: int", Files.readString(path))
    }

    @Test
    fun `renaming the source after the final check cannot redirect generation`(
        @TempDir root: Path,
    ) {
        val manual = Files.writeString(root.resolve("Bar.resi"), "let manual: int")
        val source = localSource(root)
        val original = TextDocumentIdentifier(root.resolve("Foo.res").toUri().toASCIIString())
        val renamed = TextDocumentIdentifier(root.resolve("Bar.res").toUri().toASCIIString())
        val symbols = Mockito.mock(TextDocumentService::class.java)
        val server = Mockito.mock(RescriptLanguageServer::class.java)
        Mockito.`when`(server.textDocumentService).thenReturn(symbols)
        Mockito.`when`(symbols.documentSymbol(DocumentSymbolParams(original))).thenReturn(
            CompletableFuture.completedFuture(emptyList()),
        )
        Mockito.`when`(server.createInterface(original)).thenReturn(
            CompletableFuture.completedFuture(TextDocumentIdentifier(original.uri + "i")),
        )
        Mockito.`when`(server.createInterface(renamed)).thenAnswer {
            Files.writeString(manual, "let overwritten: int")
            CompletableFuture.completedFuture(TextDocumentIdentifier(renamed.uri + "i"))
        }

        val client =
            testClient(server) { request ->
                if (request == 2) {
                    runInEdtAndWait {
                        WriteCommandAction.runWriteCommandAction(project) { source.rename(this, "Bar.res") }
                    }
                }
            }
        val job = RescriptCreateInterfaceAction.createInterface(project, source) { client }
        awaitCompletion(checkNotNull(job))
        assertEquals("Bar.res", source.name)
        assertEquals("let manual: int", Files.readString(manual))
        Mockito.verify(client, Mockito.times(1)).getDocumentIdentifier(source)
        Mockito.verify(symbols).documentSymbol(DocumentSymbolParams(original))
        Mockito.verify(server).createInterface(original)
        Mockito.verify(server, Mockito.never()).createInterface(renamed)
    }

    @Test
    fun `external creation before the VFS refresh cannot authorize an overwrite`(
        @TempDir root: Path,
    ) {
        val source = localSource(root)
        assertNull(source.parent.findChild("Foo.resi"))
        val target = Files.writeString(root.resolve("Foo.resi"), "let manual: int")
        TestDialogManager.setTestDialog(TestDialog.NO, myFixture.testRootDisposable)
        val invoked = CompletableFuture<Unit>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                invoked.complete(Unit)
                null
            }
        awaitCompletion(checkNotNull(job))
        assertFalse(invoked.isDone)
        assertEquals("let manual: int", Files.readString(target))
    }

    @Test
    fun `a replacement before confirmation cannot overwrite content hidden by a stale editor`(
        @TempDir root: Path,
    ) {
        val path = Files.writeString(root.resolve("Foo.resi"), "let before: int")
        val source = localSource(root)
        val target = checkNotNull(source.parent.findChild("Foo.resi"))
        val manager = FileDocumentManager.getInstance()
        val displayed = checkNotNull(manager.getDocument(target))
        assertEquals("let before: int", displayed.text)
        assertFalse(manager.isDocumentUnsaved(displayed))
        val timestamp = Files.getLastModifiedTime(path)
        val other = Files.writeString(root.resolve("other"), "let manual: int")
        Files.setLastModifiedTime(other, timestamp)
        Files.move(other, path, StandardCopyOption.REPLACE_EXISTING)
        assertEquals("let before: int", displayed.text)
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val invoked = CompletableFuture<Unit>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                invoked.complete(Unit)
                Files.writeString(path, "let overwritten: int")
                null
            }
        awaitCompletion(checkNotNull(job))
        assertFalse(invoked.isDone)
        assertEquals("let manual: int", Files.readString(path))
    }

    @Test
    fun `a saved editor with Windows line endings still matches the local file`(
        @TempDir root: Path,
    ) {
        Files.writeString(root.resolve("Foo.resi"), "let x: int\r\n")
        val source = localSource(root)
        val target = checkNotNull(source.parent.findChild("Foo.resi"))
        val displayed = checkNotNull(FileDocumentManager.getInstance().getDocument(target))
        assertEquals("let x: int\n", displayed.text)
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val invoked = CompletableFuture<Unit>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                invoked.complete(Unit)
                target.toNioPath().toUri().toASCIIString()
            }
        awaitCompletion(checkNotNull(job))
        assertTrue(invoked.isDone)
    }

    @Test
    fun `external creation replacement and in-place changes during analysis block generation`(
        @TempDir root: Path,
    ) {
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        for (change in listOf("create", "replace", "edit")) {
            val directory = Files.createDirectory(root.resolve(change))
            val target = directory.resolve("Foo.resi")
            if (change != "create") Files.writeString(target, "let before: int")
            val source = localSource(directory)
            val invoked = CompletableFuture<Unit>()
            val job =
                RescriptCreateInterfaceAction.generate(
                    project,
                    source,
                    isReady = {
                        // Write via NIO only, without notifying or refreshing the IDE.
                        when (change) {
                            "create" -> {
                                Files.writeString(target, "let manual: int")
                            }

                            "replace" -> {
                                val other = Files.writeString(directory.resolve("other"), "let manual: int")
                                Files.move(other, target, StandardCopyOption.REPLACE_EXISTING)
                            }

                            else -> {
                                val timestamp = Files.getLastModifiedTime(target)
                                Files.writeString(target, "let manual: int")
                                Files.setLastModifiedTime(target, timestamp)
                            }
                        }
                        true
                    },
                ) {
                    invoked.complete(Unit)
                    null
                }
            awaitCompletion(checkNotNull(job))
            assertFalse(invoked.isDone, change)
            assertEquals("let manual: int", Files.readString(target), change)
        }
    }

    @Test
    fun `a new interface can be generated when the sibling remains absent`(
        @TempDir root: Path,
    ) {
        val source = localSource(root)
        val target = root.resolve("Foo.resi")
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                Files.writeString(target, "let x: int", java.nio.file.StandardOpenOption.CREATE_NEW)
                target.toUri().toString()
            }
        awaitCompletion(checkNotNull(job))
        assertEquals("let x: int", Files.readString(target))
    }

    @Test
    fun `cancelling the readiness check prevents the write request`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1").virtualFile
        val started = CompletableFuture<Unit>()
        val ready = CompletableDeferred<Boolean>()
        val invoked = CompletableFuture<Unit>()
        val job =
            checkNotNull(
                RescriptCreateInterfaceAction.generate(
                    project,
                    source,
                    isReady = {
                        started.complete(Unit)
                        ready.await()
                    },
                ) {
                    invoked.complete(Unit)
                    null
                },
            )
        PlatformTestUtil.waitForFuture(started, 10_000)
        job.cancel()
        awaitCompletion(job)
        ready.complete(true)
        assertTrue(job.isCancelled)
        assertFalse(invoked.isDone)
    }

    @Test
    fun `an unavailable analyzer cannot start a destructive request`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1").virtualFile
        val target = myFixture.addFileToProject("Foo.resi", "let original: int")
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val invoked = CompletableFuture<Unit>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { false }) {
                invoked.complete(Unit)
                null
            }
        awaitCompletion(checkNotNull(job))
        assertFalse(invoked.isDone)
        assertEquals("let original: int", target.text)
    }

    @Test
    fun `editing the target while confirming prevents dispatch`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1").virtualFile
        val target = myFixture.addFileToProject("Foo.resi", "let old: int").virtualFile
        val document = FileDocumentManager.getInstance().getDocument(target)!!
        TestDialogManager.setTestDialog(
            TestDialog {
                WriteCommandAction.runWriteCommandAction(project) { document.setText("let newer: int") }
                Messages.YES
            },
            myFixture.testRootDisposable,
        )
        val invoked = CompletableFuture<Unit>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                invoked.complete(Unit)
                "file://${target.path}"
            }
        awaitCompletion(checkNotNull(job))
        assertFalse(invoked.isDone)
        assertEquals("let newer: int", document.text)
    }

    @Test
    fun `editing the target during a request preserves unsaved changes`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1").virtualFile
        val target = myFixture.addFileToProject("Foo.resi", "let old: int").virtualFile
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val started = CompletableFuture<Unit>()
        val reply = CompletableDeferred<String>()
        val job =
            RescriptCreateInterfaceAction.generate(project, source, { true }) {
                started.complete(Unit)
                reply.await()
            }
        PlatformTestUtil.waitForFuture(started, 10_000)
        val document = FileDocumentManager.getInstance().getDocument(target)!!
        WriteCommandAction.runWriteCommandAction(project) { document.setText("let newer: int") }
        reply.complete("file://${target.path}")
        awaitCompletion(checkNotNull(job))
        assertTrue(FileDocumentManager.getInstance().isDocumentUnsaved(document))
        assertEquals("let newer: int", document.text)
        assertFalse(FileEditorManager.getInstance(project).isFileOpen(target))
    }

    @Test
    fun `a delayed server suspends off the EDT and cancellation discards the late reply`() {
        val source = myFixture.addFileToProject("Foo.res", "let x = 1").virtualFile
        val signature = myFixture.addFileToProject("Foo.resi", "let old: int").virtualFile
        TestDialogManager.setTestDialog(TestDialog.YES, myFixture.testRootDisposable)
        val started = CompletableFuture<Boolean>()
        val reply = CompletableDeferred<String>()
        val job =
            checkNotNull(
                RescriptCreateInterfaceAction.generate(project, source, { true }) {
                    val app = ApplicationManager.getApplication()
                    started.complete(!app.isDispatchThread && !app.isWriteAccessAllowed && !app.isReadAccessAllowed)
                    reply.await()
                },
            )
        try {
            assertTrue(PlatformTestUtil.waitForFuture(started, 5_000))
            assertTrue(job.isActive)
        } finally {
            job.cancel()
            awaitCompletion(job)
        }
        assertTrue(job.isCancelled)
        reply.complete("file://${signature.path}")
        assertFalse(FileEditorManager.getInstance(project).isFileOpen(signature))
    }

    @Test
    fun `unsaved source or interface prevents requests and preserves both documents`() {
        val manager = FileDocumentManager.getInstance()
        for (extension in listOf("res", "resi")) {
            val source = myFixture.addFileToProject("Foo$extension.res", "let x = 1").virtualFile
            val target = myFixture.addFileToProject("Foo$extension.resi", "let x: int").virtualFile
            val dirty = manager.getDocument(if (extension == "res") source else target)!!
            WriteCommandAction.runWriteCommandAction(project) { dirty.setText("// unsaved edits") }
            val job = RescriptCreateInterfaceAction.generate(project, source, { true }) { error("Unexpected request") }
            assertNull(job)
            assertTrue(manager.isDocumentUnsaved(dirty))
            assertEquals("// unsaved edits", dirty.text)
        }
    }

    @Test
    fun `only a local URI for the expected sibling is accepted`() {
        val path = "/work dir/Foo.res"
        assertTrue(RescriptCreateInterfaceAction.matchesInterface("file:///work%20dir/Foo.resi", path))
        assertTrue(RescriptCreateInterfaceAction.matchesInterface("file:///C:/src/Foo.resi", "C:/src/Foo.res"))
        listOf(
            "file:///work%20dir/Other.resi",
            "file:///work%20dir/Foo.res",
            "file:///work%20dir/../Foo.resi",
            "file://remote/work%20dir/Foo.resi",
            "file:///work%20dir/Foo.resi?x",
            "https:///work%20dir/Foo.resi",
            "not a URI",
        ).forEach { assertFalse(RescriptCreateInterfaceAction.matchesInterface(it, path), it) }
    }

    private fun createEvent(file: VirtualFile?): AnActionEvent {
        val builder =
            SimpleDataContext
                .builder()
                .add(CommonDataKeys.PROJECT, project)
        if (file != null) {
            builder.add(CommonDataKeys.VIRTUAL_FILE, file)
        }
        val context = builder.build()
        return AnActionEvent.createEvent(context, Presentation(), "test", ActionUiKind.NONE, null)
    }
}
