package com.rescript.test

import com.google.gson.JsonParser
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.intention.IntentionActionDelegate
import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching
import com.intellij.codeInsight.lookup.LookupManager
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.EDT
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.ui.popup.util.PopupUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.nio.file.Path
import javax.swing.JList
import javax.swing.RootPaneContainer
import kotlin.io.path.appendText
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Drives the editor of the installed IDE. This activity is packaged only in the test companion. */
class LspIdeTest : ProjectActivity {
    private val root = Path.of(System.getProperty("rescript.test.root"))
    private val trace = root.resolve("lsp.log")
    private val projectDir = root.resolve("fixture")
    private val symbol = "answerFromLibrary"
    private val source = "let answer: int = Library.$symbol\n"

    override suspend fun execute(project: Project) {
        try {
            check(!GraphicsEnvironment.isHeadless())
            check(project.basePath == projectDir.toString())
            step("project opened ${ApplicationInfo.getInstance().build}")
            val plan = root.resolve("actions.json")
            if (plan.exists()) exerciseActions(project, plan) else exercise(project)
            root.resolve("result").writeText("PASS")
        } catch (failure: Throwable) {
            root.resolve("failure").writeText(failure.stackTraceToString())
            root.resolve("result").writeText("FAIL")
            throw failure
        }
    }

    private fun step(message: String) = root.resolve("steps.log").appendText("$message\n")

    private suspend fun exercise(project: Project) {
        val files = FileEditorManager.getInstance(project)
        val mainFile = projectDir.resolve("src/Main.res")
        val main = checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(mainFile))
        val editor =
            withContext(Dispatchers.EDT) {
                checkNotNull(files.openTextEditor(OpenFileDescriptor(project, main), true))
            }
        await("Main.res visible and indexed") {
            !DumbService.isDumb(project) && editor.contentComponent.isShowing &&
                files.selectedTextEditor == editor && editor.document.text == source
        }
        await("LSP didOpen") { trace.exists() && "opened" in trace.readText() }

        val end = source.trimEnd().length
        await("clean baseline") { errors(editor).isEmpty() }
        edit(editor, source.trimEnd() + ")\n")
        await("syntax error on unmatched closing parenthesis") {
            errors(editor).any {
                it.startOffset == end && it.endOffset == end + 1 && !it.description.isNullOrBlank()
            }
        }
        edit(editor, source)
        await("diagnostic cleared") {
            errors(editor).isEmpty() && trace.readText().substringAfter("syntax error", "").contains("cleared")
        }

        edit(editor, source.replace(symbol, "answerFrom"))
        await("completion prefix synchronized") { trace.readText().contains("prefix") }
        invoke(editor, IdeActions.ACTION_CODE_COMPLETION)
        await("visible completion $symbol") {
            val lookup = LookupManager.getActiveLookup(editor)
            val candidate = lookup?.items?.firstOrNull { it.lookupString == symbol }
            if (lookup != null && lookup.component.isShowing && candidate != null) {
                lookup.setCurrentItem(candidate)
                true
            } else {
                false
            }
        }
        invoke(editor, IdeActions.ACTION_CHOOSE_LOOKUP_ITEM)
        await("completion inserted") { editor.document.text == source && LookupManager.getActiveLookup(editor) == null }
        withContext(Dispatchers.EDT) {
            FileDocumentManager.getInstance().saveDocument(editor.document)
            editor.caretModel.moveToOffset(source.indexOf(symbol) + 1)
        }
        invoke(editor, IdeActions.ACTION_GOTO_DECLARATION)
        val library = "let $symbol = 42\nlet answerFromElsewhere = 0\n"
        await("definition Library.res:1:5") {
            val target = files.selectedTextEditor
            target != null &&
                target.virtualFile?.path == projectDir.resolve("src/Library.res").toString() &&
                target.caretModel.offset == "let ".length &&
                target.document.text == library
        }
        val target = withContext(Dispatchers.EDT) { checkNotNull(files.selectedTextEditor) }
        await("Library.res opened by LSP") { trace.readText().contains("library opened") }
        invoke(target, IdeActions.ACTION_SHOW_INTENTION_ACTIONS)
        await("LSP Add type annotation in the intention list") { selectAction("Add type annotation") }
        await("type annotation applied") {
            target.document.text == library.replace("$symbol =", "$symbol: int =")
        }
        withContext(Dispatchers.EDT) {
            FileDocumentManager.getInstance().saveDocument(target.document)
        }
    }

    /**
     * Open each isolated sample and exercise the platform's Alt+Enter action.
     *
     * @param project the temporary IDEA workspace
     * @param plan paths, positions and expected edits from the standalone cases
     */
    private suspend fun exerciseActions(
        project: Project,
        plan: Path,
    ) {
        val files = FileEditorManager.getInstance(project)
        for (entry in JsonParser.parseString(plan.readText()).asJsonArray) {
            val sample = entry.asJsonObject
            val id = sample["id"].asString
            val file = projectDir.resolve(sample["path"].asString)
            val vFile = checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file))
            val editor =
                withContext(Dispatchers.EDT) {
                    checkNotNull(files.openTextEditor(OpenFileDescriptor(project, vFile), true))
                }
            await("$id visible") {
                !DumbService.isDumb(project) && editor.contentComponent.isShowing &&
                    files.selectedTextEditor == editor && editor.document.text == sample["text"].asString
            }
            await("$id ready") { trace.exists() && "$id ready" in trace.readLines() }
            val at = sample["at"].asJsonObject["start"].asJsonObject
            withContext(Dispatchers.EDT) {
                val lineStart = editor.document.getLineStartOffset(at["line"].asInt)
                editor.caretModel.moveToOffset(lineStart + at["character"].asInt)
            }
            val title = if (sample["apply"].asBoolean) sample["title"].asString else null
            val evidence = if (sample.has("unavailable")) "unavailable" else "offered"
            await("$id LSP $evidence") { "$id $evidence" in trace.readLines() }
            invoke(editor, IdeActions.ACTION_SHOW_INTENTION_ACTIONS)
            if (title == null) {
                val allowed = sample["allowed"].asJsonArray.map { it.asString }
                await("$id no matching LSP item") { selectAction(null, allowed) }
            } else {
                await("$id popup") { selectAction(title) }
                await("$id applied") {
                    editor.document.text == sample["after"].asString && "$id edited" in trace.readLines()
                }
            }
            withContext(Dispatchers.EDT) {
                check(editor.document.text == sample["after"].asString)
                FileDocumentManager.getInstance().saveAllDocuments()
                files.closeFile(vFile)
            }
        }
    }

    /**
     * Act only on items from the platform LSP provider, never native intentions.
     *
     * @param title exact item to accept, or null for the negative controls
     * @param allowed expected unrelated LSP refactorings in a negative case
     * @return whether the expected popup was observed
     */
    private fun selectAction(
        title: String?,
        allowed: List<String> = emptyList(),
    ): Boolean {
        for (window in Window.getWindows()) {
            if (!window.isShowing || window !is RootPaneContainer) continue
            for (list in UIUtil.findComponentsOfType(window.rootPane, JList::class.java)) {
                if (!list.isShowing) continue
                val popup = PopupUtil.getPopupContainerFor(list) as? ListPopup ?: continue
                val items =
                    (0 until list.model.size).mapNotNull { index ->
                        (list.model.getElementAt(index) as? IntentionActionWithTextCaching)?.let { index to it }
                    }
                if (items.isEmpty()) continue
                val lsp = items.filter { (_, item) -> provider(item).startsWith("com.intellij.platform.lsp.") }
                if (title == null) {
                    check(lsp.all { it.second.text in allowed })
                    if (!lsp.map { it.second.text }.containsAll(allowed)) return false
                    step("dismiss popup with ${items.size} items, unrelated LSP entries $allowed")
                    popup.cancel()
                    return true
                }
                val (index, item) = lsp.singleOrNull { it.second.text == title } ?: continue
                list.selectedIndex = index
                step("select $title from ${provider(item)}")
                popup.handleSelect(true)
                return true
            }
        }
        return false
    }

    private fun provider(item: IntentionActionWithTextCaching): String =
        IntentionActionDelegate.unwrap(item.action).javaClass.name

    private fun errors(editor: Editor): List<HighlightInfo> =
        DocumentMarkupModel
            .forDocument(editor.document, editor.project, true)
            .allHighlighters
            .mapNotNull { HighlightInfo.fromRangeHighlighter(it) }
            .filter { it.severity == HighlightSeverity.ERROR }

    /**
     * Replace the open editor's content as a single undoable edit.
     *
     * @param editor the active Main.res editor
     * @param text expected full document after the edit
     */
    private suspend fun edit(
        editor: Editor,
        text: String,
    ) = withContext(Dispatchers.EDT) {
        WriteCommandAction.runWriteCommandAction(editor.project) {
            editor.document.setText(text)
            editor.caretModel.moveToOffset(text.trimEnd().length)
        }
        FileDocumentManager.getInstance().saveDocument(editor.document)
        step("edit ${text.trimEnd()}")
    }

    /**
     * Use the editor's action context, leaving the platform to resolve the provider.
     *
     * @param editor the target of the IDE action
     * @param id registered platform action ID
     */
    private suspend fun invoke(
        editor: Editor,
        id: String,
    ) = withContext(Dispatchers.EDT) {
        step("action $id")
        val manager = ActionManager.getInstance()
        val action = checkNotNull(manager.getAction(id))
        manager.tryToExecute(action, null, editor.contentComponent, ActionPlaces.KEYBOARD_SHORTCUT, true)
    }

    /**
     * Poll on the EDT without blocking editor events or indexing.
     *
     * @param label the condition recorded in the run log
     * @param ready the IDE state to observe
     */
    private suspend fun await(
        label: String,
        ready: () -> Boolean,
    ) {
        step("waiting $label")
        withTimeout(60_000) {
            while (!withContext(Dispatchers.EDT) { ready() }) delay(150)
        }
        step("observed $label")
    }
}
