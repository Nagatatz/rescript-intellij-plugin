package com.rescript.plugin.samples

import com.intellij.codeInsight.lookup.Lookup
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.ExtensionTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import com.rescript.plugin.IntelliJPlatformExtension
import com.rescript.plugin.behavior.TransformationBehaviorFixture
import com.rescript.plugin.hierarchy.RescriptDependencyAnalyzer
import com.rescript.plugin.hierarchy.RescriptDependencyAnalyzer.ReferenceKind.INCLUDE
import com.rescript.plugin.hierarchy.RescriptDependencyAnalyzer.ReferenceKind.OPEN
import com.rescript.plugin.inspection.RescriptMismatchedJsxTagInspection
import com.rescript.plugin.lsp.RescriptLspServerSupportProvider
import com.rescript.plugin.lsp.RescriptWorkspaceDiscovery
import com.rescript.plugin.wizard.IntegrationTestSupport
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Exercises native plugin operations on independent copies of the same two-package workspace. */
@ExtendWith(IntelliJPlatformExtension::class)
class RescriptSampleProjectIntegrationTest {
    private lateinit var myFixture: CodeInsightTestFixture
    private lateinit var project: Project
    private val testDataPath = "src/integrationTest/testData/editor-workspace"
    private val root by lazy {
        // Keep npm manifests on disk. The IDE's Node.js registry retains package.json pointers
        // beyond light fixture teardown when inspecting these files.
        for (pkg in listOf("packages/core", "packages/ui")) {
            myFixture.copyDirectoryToProject("$pkg/src", "workspace/$pkg/src")
            myFixture.copyFileToProject("$pkg/rescript.json", "workspace/$pkg/rescript.json")
        }
        checkNotNull(myFixture.findFileInTempDir("workspace"))
    }
    private val editorText: String get() = myFixture.editor.document.text
    private val core = "packages/core/src"
    private val ui = "packages/ui/src"
    private val extract = "Extract module to file"
    private val publish = "Add declaration to interface file"
    private val hide = "Remove declaration from interface"

    @TempDir
    lateinit var disk: Path

    @BeforeEach
    fun prepareNativeEditor() {
        // A light project's base may contain unrelated temporary workspaces. Avoid starting their
        // language servers during native completion and highlighting. Teardown restores the EP.
        val providers = LspIntegrationProvider.EP_NAME
        ExtensionTestUtil.maskExtensions(
            providers,
            providers.extensionList.filterNot { it is RescriptLspServerSupportProvider },
            myFixture.testRootDisposable,
        )
        PsiTestUtil.addContentRoot(myFixture.module, myFixture.tempDirFixture.findOrCreateDir(""))
    }

    @AfterEach
    fun removeContentRoot() {
        PsiTestUtil.removeContentEntry(myFixture.module, myFixture.tempDirFixture.findOrCreateDir(""))
    }

    @Test
    fun `extracting a referenced module creates one sibling and preserves the consumer output`() {
        open("$core/Order.res", "Fee")
        val before = snapshot()
        installCompiler()
        checkCore()
        myFixture.launchAction(myFixture.findSingleIntention(extract))

        val expected =
            before +
                mapOf(
                    "$core/Order.res" to "let total = Fee.add(Price.double(Price.base))\n",
                    "$core/Fee.res" to "\n  let add = amount => amount + 2\n",
                )
        assertEquals(expected, snapshot())
        checkCore()
        // File creation is a global undo operation. Accept only the expected confirmation.
        TestDialogManager.setTestDialog(
            { message ->
                assertEquals("Undo $extract?", message)
                Messages.OK
            },
            myFixture.testRootDisposable,
        )
        undo("$core/Order.res")
        assertEquals(before, snapshot())
        checkCore()
    }

    @Test
    fun `extraction is withdrawn when a sibling with the target name appears`() {
        open("$core/Order.res", "Fee")
        myFixture.findSingleIntention(extract)
        myFixture.addFileToProject("workspace/$core/Fee.res", "let add = amount => amount + 500\n")
        assertUnavailable(extract)
    }

    @Test
    fun `nested modules and module aliases cannot be extracted as top level files`() {
        open("$ui/Shop.res", "Badge")
        assertUnavailable(extract)
        myFixture.addFileToProject("workspace/$ui/Alias.res", "module Costs = Price\n")
        open("$ui/Alias.res", "Costs")
        assertUnavailable(extract)
    }

    @Test
    fun `removing an exported value breaks its consumer until one undo restores the interface`() {
        open("$core/Price.resi", "double")
        val before = snapshot()
        installCompiler()
        checkCore()
        myFixture.launchAction(myFixture.findSingleIntention(hide))
        assertEquals(before + ("$core/Price.resi" to "let base: int\nlet euroBase: int\n"), snapshot())
        checkCore("Order.res" to "The value double can't be found in Price")
        undo("$core/Price.resi")
        assertEquals(before, snapshot())
        checkCore()
    }

    @Test
    fun `publishing a private variant makes it usable in a separate file and prevents duplicate exports`() {
        open("$core/Main.res")
        replace("Console.log", "let preferred: Price.currency = USD\nConsole.log")
        open("$core/Price.res", "currency")
        val before = snapshot()
        installCompiler()
        checkCore("Main.res" to "This type constructor, `Price.currency`, can't be found.")
        myFixture.launchAction(myFixture.findSingleIntention(publish))
        val expected = before.getValue("$core/Price.resi") + "type currency = USD | EUR\n"
        assertEquals(before + ("$core/Price.resi" to expected), snapshot())
        assertUnavailable(publish)
        checkCore()
    }

    @Test
    fun `interface actions respect the active side and a missing local interface`() {
        open("$core/Price.res", "double")
        assertUnavailable(hide)
        assertUnavailable(publish)
        open("$core/Price.resi", "double")
        assertUnavailable(publish)
        open("$core/Order.res", "total")
        assertUnavailable(publish)
    }

    @Test
    fun `switch file targets the local interface even when another package exports the same module`() {
        open("$core/Price.res")
        switchTo("$core/Price.resi")
    }

    @Test
    fun `switch file from a UI interface opens its own implementation`() {
        open("$ui/Price.resi")
        switchTo("$ui/Price.res")
    }

    @Test
    fun `switch file never substitutes an interface from another package`() {
        open("$core/Order.res")
        myFixture.addFileToProject("workspace/$ui/Order.resi", "let total: string\n")
        switchTo("$core/Order.res")
    }

    @Test
    fun `selecting a constructor from another file inserts its payload and places the caret on the hole`() {
        open("$core/Main.res", "Pickup")
        val original = editorText
        replace("Pickup", "")
        val candidates = checkNotNull(myFixture.completeBasic())
        val names = candidates.map { it.lookupString }
        assertTrue(names.containsAll(listOf("Pickup", "Courier")), names.toString())
        assertFalse("USD" in names || "Some" in names, names.toString())
        checkNotNull(myFixture.lookup).setCurrentItem(candidates.single { it.lookupString == "Courier" })
        myFixture.finishLookup(Lookup.NORMAL_SELECT_CHAR)
        myFixture.checkResult(original.replace("Pickup", "Courier(<caret>_)"))
    }

    @Test
    fun `completion refreshes constructors after the defining module changes`() {
        open("$core/Main.res", "Pickup")
        replace("Pickup", "")
        val consumer = editorText
        val original = checkNotNull(myFixture.completeBasic()).map { it.lookupString }
        assertTrue("Pickup" in original && "Courier" in original, original.toString())
        checkNotNull(myFixture.lookup).hideLookup(true)
        // Keep the incomplete consumer open while changing the provider in another document.
        val module = checkNotNull(FileDocumentManager.getInstance().getDocument(file("$core/Shipping.res")))
        replace("Pickup | Courier(string)", "Locker | Collect", module)
        assertEquals(consumer, editorText)
        val refreshed = checkNotNull(myFixture.completeBasic()).map { it.lookupString }
        assertTrue("Locker" in refreshed && "Collect" in refreshed, refreshed.toString())
        assertFalse("Pickup" in refreshed || "Courier" in refreshed, refreshed.toString())
    }

    @Test
    fun `a record opening brace suppresses variant completions without inserting a constructor`() {
        open("$core/Main.res", "Pickup")
        val offset = myFixture.editor.caretModel.offset
        replace("Pickup", "{")
        myFixture.editor.caretModel.moveToOffset(offset + 1)
        val before = snapshot()
        val names = myFixture.completeBasic().orEmpty().map { it.lookupString }
        assertFalse("Pickup" in names || "Courier" in names, names.toString())
        assertEquals(before, snapshot())
    }

    @Test
    fun `committed PSI updates nested include and open paths without indexing comments or strings`() {
        open("$ui/Shop.res")
        val original = listOf(OPEN to "Price", INCLUDE to "Fee")
        assertEquals(original, references())
        replace("include Fee", "include Price.Details")
        assertEquals(listOf(OPEN to "Price", INCLUDE to "Price.Details"), references())
        replace("open Price", "// open Price")
        assertEquals(listOf(INCLUDE to "Price.Details"), references())
        undo("$ui/Shop.res")
        assertEquals(listOf(OPEN to "Price", INCLUDE to "Price.Details"), references())
        undo("$ui/Shop.res")
        assertEquals(original, references())
    }

    @Test
    fun `typing in a qualified closing tag renames only the nested pair and undoes both sides`() {
        open("$ui/View.res")
        val text = editorText
        myFixture.editor.caretModel.moveToOffset(text.indexOf("</Shop.Card>") + "</Shop.Card".length)
        TransformationBehaviorFixture(myFixture).appliedAndUndo(text.replace("Shop.Card", "Shop.Cards")) {
            myFixture.type("s")
        }
    }

    @Test
    fun `the JSX warning tracks the closing name after edits and clears when repaired`() {
        myFixture.enableInspections(RescriptMismatchedJsxTagInspection())
        open("$ui/View.res")
        assertTrue(jsxWarnings().isEmpty())
        replace("</Shop.Card>", "</Shop.Cart>")
        val message = "Closing tag 'Shop.Cart' does not match opening tag 'Shop.Card'"
        val start = editorText.indexOf("Shop.Cart")
        assertEquals(listOf(Triple(message, start, start + "Shop.Cart".length)), jsxWarnings())
        replace("<span />", "<span /><br />")
        val shifted = start + "<br />".length
        assertEquals(listOf(Triple(message, shifted, shifted + "Shop.Cart".length)), jsxWarnings())
        replace("</Shop.Cart>", "</Shop.Card>")
        assertTrue(jsxWarnings().isEmpty())
    }

    @Test
    fun `fixing an unmatched tag by typing leaves the opening tag intact`() {
        open("$ui/View.res")
        val original = editorText
        replace("</Shop.Card>", "</Shop.Car>")
        val offset = editorText.indexOf("</Shop.Car>") + "</Shop.Car".length
        myFixture.editor.caretModel.moveToOffset(offset)
        TransformationBehaviorFixture(myFixture).appliedAndUndo(original) { myFixture.type("d") }
    }

    @Test
    fun `typing an angle bracket completes a qualified tag with a callback attribute`() {
        open("$ui/View.res")
        replace("<span />", "<Shop.Button onClick={_ => ()}")
        val before = editorText
        myFixture.editor.caretModel.moveToOffset(before.indexOf("</Shop.Card>"))
        val expected = before.replace("</Shop.Card>", "></Shop.Button></Shop.Card>")
        TransformationBehaviorFixture(myFixture).appliedAndUndo(expected) { myFixture.type(">") }
    }

    @Test
    fun `typing a self closing terminator never inserts an extra closing tag`() {
        open("$ui/View.res")
        val original = editorText
        replace("<span />", "<span /")
        myFixture.editor.caretModel.moveToOffset(editorText.indexOf("</Shop.Card>"))
        TransformationBehaviorFixture(myFixture).appliedAndUndo(original) { myFixture.type(">") }
    }

    @Test
    fun `pnpm workspace edits override npm globs and refresh the language server candidates`() {
        val coreRoot = disk.resolve("packages/core")
        val uiRoot = disk.resolve("packages/ui")
        copyWorkspaceToDisk()
        val config = disk.resolve("pnpm-workspace.yaml")
        Files.createDirectories(disk.resolve("archive"))
        Files.copy(coreRoot.resolve("rescript.json"), disk.resolve("archive/rescript.json"))
        assertEquals(setOf(coreRoot, uiRoot), layout().packageRoots.toSet())
        Files.writeString(config, "packages:\n  - 'packages/ui'\n")
        assertEquals(listOf(uiRoot), layout().packageRoots)
        assertEquals(listOf(uiRoot.resolve("node_modules/.bin/rescript-language-server")), layout().lspBinCandidates())
        Files.writeString(config, "packages:\n  - 'packages/core'\n")
        assertEquals(listOf(coreRoot), layout().packageRoots)
        Files.delete(config)
        assertEquals(setOf(coreRoot, uiRoot), layout().packageRoots.toSet())
    }

    @Test
    fun `new configs are detected once and generated packages are excluded across overlapping globs`() {
        copyWorkspaceToDisk()
        val packages = disk.resolve("packages")
        Files.writeString(disk.resolve("pnpm-workspace.yaml"), "packages:\n  - 'packages/**'\n  - 'packages/ui'\n")
        val nested = Files.createDirectories(packages.resolve("extras/widgets"))
        val generated = Files.createDirectories(packages.resolve("ui/node_modules/vendor"))
        val source = packages.resolve("core/rescript.json")
        Files.copy(source, generated.resolve("rescript.json"))
        val initial = listOf(packages.resolve("core"), packages.resolve("ui")).sorted()
        assertEquals(initial, layout().packageRoots.sorted())
        Files.copy(source, nested.resolve("bsconfig.json"))
        assertEquals((initial + listOf(nested)).sorted(), layout().packageRoots.sorted())
        Files.delete(packages.resolve("ui/rescript.json"))
        assertEquals(listOf(packages.resolve("core"), nested).sorted(), layout().packageRoots.sorted())
    }

    private fun layout() = RescriptWorkspaceDiscovery.discover(disk.toString())

    private fun references() =
        RescriptDependencyAnalyzer.extractModuleReferences(myFixture.file).map { it.kind to it.modulePath }

    private fun jsxWarnings() =
        myFixture
            .doHighlighting()
            .filter { it.inspectionToolId == "RescriptMismatchedJsxTag" }
            .map {
                assertEquals(HighlightSeverity.WARNING, it.severity)
                Triple(it.description, it.startOffset, it.endOffset)
            }

    private fun file(path: String) = checkNotNull(root.findFileByRelativePath(path)) { path }

    /**
     * Open a physical fixture file for the next operation.
     *
     * @param path file relative to the workspace root
     * @param anchor text at which to position the caret, defaulting to the start of the file
     */
    private fun open(
        path: String,
        anchor: String = "",
    ) {
        myFixture.configureFromExistingVirtualFile(file(path))
        val offset = editorText.indexOf(anchor)
        require(offset >= 0) { "Missing $anchor in $path" }
        myFixture.editor.caretModel.moveToOffset(offset)
    }

    private fun switchTo(expected: String) {
        val before = snapshot()
        val action = checkNotNull(ActionManager.getInstance().getAction("ReScript.SwitchFile"))
        assertTrue(myFixture.testAction(action).isEnabledAndVisible)
        assertEquals(listOf(file(expected)), FileEditorManager.getInstance(project).selectedFiles.toList())
        assertEquals(before, snapshot())
    }

    private fun assertUnavailable(name: String) {
        val before = snapshot()
        assertTrue(myFixture.filterAvailableIntentions(name).isEmpty(), name)
        assertEquals(before, snapshot())
    }

    /**
     * Apply one document change and commit it for the next PSI analysis.
     *
     * @param target unique text to replace
     * @param replacement new text for the selected range
     * @param document edited document, defaulting to the active editor
     */
    private fun replace(
        target: String,
        replacement: String,
        document: Document = myFixture.editor.document,
    ) {
        val start = document.text.indexOf(target)
        require(start >= 0 && start == document.text.lastIndexOf(target)) { target }
        WriteCommandAction.runWriteCommandAction(project) {
            document.replaceString(start, start + target.length, replacement)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)
    }

    private fun undo(path: String) {
        val editor = checkNotNull(FileEditorManager.getInstance(project).getSelectedEditor(file(path)))
        val manager = UndoManager.getInstance(project)
        assertTrue(manager.isUndoAvailable(editor), path)
        manager.undo(editor)
        PsiDocumentManager.getInstance(project).commitAllDocuments()
    }

    /** Include newly created files and unsaved editor changes in each full workspace comparison. */
    private fun snapshot(): Map<String, String> =
        buildMap {
            PsiDocumentManager.getInstance(project).commitAllDocuments()
            VfsUtilCore.iterateChildrenRecursively(root, null) { entry ->
                if (!entry.isDirectory) {
                    val path = checkNotNull(VfsUtilCore.getRelativePath(entry, root))
                    put(path, checkNotNull(FileDocumentManager.getInstance().getDocument(entry)).text)
                }
                true
            }
        }

    private fun copyWorkspaceToDisk() {
        IntegrationTestSupport.writeFiles(disk, snapshot())
        val manifests =
            listOf("package.json", "package-lock.json", "packages/core/package.json", "packages/ui/package.json")
        for (path in manifests) {
            Files.copy(Path.of(testDataPath, path), disk.resolve(path))
        }
    }

    private fun installCompiler() {
        copyWorkspaceToDisk()
        val install =
            IntegrationTestSupport.exec(
                disk,
                listOf("npm", "ci", "--prefer-offline", "--ignore-scripts", "--no-audit", "--no-fund"),
            )
        assertTrue(install.succeeded, install.stdout + install.stderr)
    }

    /**
     * Build a fresh copy per observation so a stale JS or interface artifact cannot satisfy the assertion.
     *
     * @param expectedError consumer filename and diagnostic, or null for a runnable program
     */
    private fun checkCore(expectedError: Pair<String, String>? = null) {
        val stage = Files.createTempDirectory(disk, "core-")
        val sources =
            snapshot()
                .filterKeys { it.startsWith("packages/core/") }
                .mapKeys { it.key.removePrefix("packages/core/") }
        IntegrationTestSupport.writeFiles(stage, sources)
        Files.copy(disk.resolve("packages/core/package.json"), stage.resolve("package.json"))
        val build =
            IntegrationTestSupport.exec(stage, listOf("node", "../node_modules/rescript/cli/rescript.js", "build"))
        val output = build.stdout + build.stderr
        if (expectedError != null) {
            val (consumer, diagnostic) = expectedError
            assertFalse(build.succeeded, output)
            assertTrue(output.contains(consumer) && output.contains(diagnostic), output)
            println("ReScript rejected $consumer as expected: $diagnostic")
            return
        }
        assertTrue(build.succeeded, output)
        val run = IntegrationTestSupport.exec(stage, listOf("node", "src/Main.res.js"))
        assertTrue(run.succeeded, run.stdout + run.stderr)
        assertEquals("42", run.stdout.trim())
        println("ReScript built core and Node printed ${run.stdout.trim()}")
    }
}
