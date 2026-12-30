package com.rescript.test

import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching
import com.intellij.codeInsight.intention.impl.IntentionListStep
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.vfs.VirtualFile

/**
 * Tracks the intention list opened by one action on one editor. An initial partial list
 * cannot establish the absence of a quick fix.
 *
 * @param file the file of the unique selected editor
 * @param existing popups already present when invoking the action
 */
class IntentionPopupProbe(
    private val file: VirtualFile,
    private val existing: List<JBPopup>,
) {
    private var previous: List<IntentionActionWithTextCaching>? = null
    private var previousPopup: ListPopup? = null
    private var previousReply: String? = null

    /** Find a single new intention popup owned by the editor, ignoring other windows and submenus. */
    fun current(popups: List<JBPopup>): ListPopup? =
        popups.filterIsInstance<ListPopup>().singleOrNull {
            it !in existing && it.isVisible && (it.listStep as? IntentionListStep)?.psiFile?.virtualFile === file
        }

    /**
     * Check the rendered rows against the complete intention step on successive EDT turns.
     *
     * @param popup the current intention popup
     * @param rows the actual visible list model
     * @param reply last completed response ticket, or null while a request is pending
     * @return true once the popup, response and complete set of rows agree across turns
     */
    fun complete(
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
}
