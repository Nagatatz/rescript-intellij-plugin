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
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.URI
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
        var prompted = false
        TestDialogManager.setTestDialog(
            TestDialog {
                prompted = true
                Messages.NO
            },
            myFixture.testRootDisposable,
        )
        action.actionPerformed(createEvent(source.virtualFile))
        assertTrue(prompted)
        assertEquals("let old: int", signature.text)
    }

    private fun awaitCompletion(job: Job) {
        val finished = CompletableFuture<Unit>()
        job.invokeOnCompletion { finished.complete(Unit) }
        PlatformTestUtil.waitForFuture(finished, 10_000)
    }

    @Test
    fun `the approved sibling opens on a successful response`() {
        // The fixture's temp:// files need not be inside the project's file:// directory.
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

    private fun createEvent(file: com.intellij.openapi.vfs.VirtualFile?): AnActionEvent {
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
