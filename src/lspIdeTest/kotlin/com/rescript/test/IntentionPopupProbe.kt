package com.rescript.test

import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching
import com.intellij.codeInsight.intention.impl.IntentionListStep
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.ListPopup

/**
 * Tracks the intention list opened by one action on one editor. An initial partial list
 * cannot establish the absence of a quick fix.
 *
 * @param editor the selected editor that received the action
 * @param existing popups already present when invoking the action
 */
class IntentionPopupProbe(
    private val editor: Editor,
    private val existing: List<JBPopup>,
) {
    private var previous: List<IntentionActionWithTextCaching>? = null
    private var previousPopup: ListPopup? = null
    private var previousReply: String? = null

    // Build 262 exposes the PSI file, but no getter for the editor the intention will actually use.
    // Fail the companion on an incompatible SDK instead of falling back to window ownership.
    private val editorField = IntentionListStep::class.java.getDeclaredField("myEditor").apply { isAccessible = true }

    /** Select a single new intention popup from the showing Swing lists for this exact editor. */
    fun current(visible: List<ListPopup>): ListPopup? =
        visible.singleOrNull { popup ->
            val step = popup.listStep as? IntentionListStep ?: return@singleOrNull false
            existing.none { it === popup } && editorField.get(step) === editor
        }

    /**
     * Check the rendered rows against the complete intention step on successive EDT turns.
     *
     * @param popup the current intention popup
     * @param rows the actual visible list model
     * @param reply last completed response ticket, or null while a request is pending
     * @return true once the popup, response and complete set of rows agree across turns
     */
    fun matchesStep(
        popup: ListPopup,
        rows: List<IntentionActionWithTextCaching>,
        reply: String?,
    ): Boolean {
        val full = reply != null && rows.isNotEmpty() && rows == popup.listStep.values
        val stable = full && previousPopup === popup && previousReply == reply && previous == rows
        previousPopup = popup
        previousReply = reply
        previous = if (full) rows.toList() else null
        return stable
    }

    /**
     * A stable list can still omit a delayed intention. An independent, synchronous collection
     * for this editor must finish and contain only the expected unrelated LSP items.
     *
     * @param allowed titles of the unrelated LSP items
     * @param displayed LSP titles from the visible intention list
     * @param collect synchronously collect LSP titles, returning null for an invalidated observation
     * @return whether the completed collection and displayed items agree
     */
    fun confirmsAbsence(
        allowed: List<String>,
        displayed: List<String>,
        collect: () -> List<String>?,
    ): Boolean {
        val completed = collect() ?: return false
        check(completed.sorted() == allowed.sorted())
        return displayed.sorted() == completed.sorted()
    }

    /** Checks shared by action invocation, synchronous collection and popup interaction. */
    companion object {
        /**
         * Reject a stale response even if the same editor is still selected.
         *
         * @param editor the editor used for this request
         * @param offset the planned caret position in the original text
         * @param original exact document contents before the action
         */
        fun checkPosition(
            editor: Editor,
            offset: Int,
            original: String,
        ) {
            check(editor.document.text == original) { "Source changed before popup selection" }
            check(editor.caretModel.caretCount == 1 && editor.caretModel.offset == offset) { "Intention caret moved" }
            check(!editor.selectionModel.hasSelection()) { "Unexpected intention selection range" }
        }
    }
}
