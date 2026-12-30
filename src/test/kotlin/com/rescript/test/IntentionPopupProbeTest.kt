package com.rescript.test

import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching
import com.intellij.codeInsight.intention.impl.IntentionListStep
import com.intellij.openapi.editor.CaretModel
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.SelectionModel
import com.intellij.openapi.ui.popup.ListPopup
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** Exercise popup identity and late rows without launching IDEA. */
class IntentionPopupProbeTest {
    private val editor = mock(Editor::class.java)
    private val step = mock(IntentionListStep::class.java)

    private fun popup(target: Editor): ListPopup =
        mock(ListPopup::class.java).also {
            val intentions = if (target === editor) step else mock(IntentionListStep::class.java)
            val field = IntentionListStep::class.java.getDeclaredField("myEditor")
            field.isAccessible = true
            field.set(intentions, target)
            `when`(it.listStep).thenReturn(intentions)
        }

    @Test
    fun ignoresOtherEditorsAndListsAlreadyOpenBeforeTheAction() {
        val old = popup(editor)
        val other = popup(mock(Editor::class.java))
        val current = popup(editor)
        val probe = IntentionPopupProbe(editor, listOf(old))
        assertNull(probe.current(listOf(other)))
        assertNull(probe.current(listOf(old, other)))
        assertSame(current, probe.current(listOf(old, other, current)))
        assertNull(probe.current(listOf(current, popup(editor))))
    }

    @Test
    fun rejectsAnotherPositionInTheSameEditor() {
        val caret = mock(CaretModel::class.java)
        val document = mock(Document::class.java)
        val selection = mock(SelectionModel::class.java)
        `when`(editor.caretModel).thenReturn(caret)
        `when`(editor.document).thenReturn(document)
        `when`(editor.selectionModel).thenReturn(selection)
        `when`(document.text).thenReturn("let x = 42")
        `when`(caret.caretCount).thenReturn(1)
        `when`(caret.offset).thenReturn(8)

        fun checkPosition() = IntentionPopupProbe.checkPosition(editor, 8, "let x = 42")

        checkPosition()
        `when`(caret.offset).thenReturn(4)
        assertThrows(IllegalStateException::class.java) { checkPosition() }
        `when`(caret.offset).thenReturn(8)
        `when`(caret.caretCount).thenReturn(2)
        assertThrows(IllegalStateException::class.java) { checkPosition() }
        `when`(caret.caretCount).thenReturn(1)
        `when`(selection.hasSelection()).thenReturn(true)
        assertThrows(IllegalStateException::class.java) { checkPosition() }
        `when`(selection.hasSelection()).thenReturn(false)
        `when`(document.text).thenReturn("let x = 43")
        assertThrows(IllegalStateException::class.java) { checkPosition() }
    }

    @Test
    fun aLateLspItemInvalidatesTheNativeOnlyList() {
        val probe = IntentionPopupProbe(editor, emptyList())
        val popup = popup(editor)
        val native = listOf(mock(IntentionActionWithTextCaching::class.java))
        val withLsp = native + mock(IntentionActionWithTextCaching::class.java)
        `when`(step.values).thenReturn(native)
        assertFalse(probe.matchesStep(popup, native, "1"))
        `when`(step.values).thenReturn(withLsp)
        assertFalse(probe.matchesStep(popup, native, "1"))
        assertFalse(probe.matchesStep(popup, withLsp, "1"))
        assertFalse(probe.matchesStep(popup, withLsp, null))
        assertFalse(probe.matchesStep(popup, withLsp, "2"))
        assertTrue(probe.matchesStep(popup, withLsp, "2"))
        assertFalse(probe.matchesStep(popup, withLsp, "3"))
        assertFalse(probe.matchesStep(popup(editor), withLsp, "3"))
    }

    @Test
    fun twoIdenticalObservationsDoNotEstablishAbsenceBeforeCollectionEnds() {
        val probe = IntentionPopupProbe(editor, emptyList())
        val popup = popup(editor)
        val rows = listOf(mock(IntentionActionWithTextCaching::class.java))
        val allowed = listOf("Add Documentation template")
        `when`(step.values).thenReturn(rows)
        assertFalse(probe.matchesStep(popup, rows, "7"))
        assertTrue(probe.matchesStep(popup, rows, "7"))
        assertFalse(probe.confirmsAbsence(allowed, allowed) { null })
        // The third observation discovers the extraction action before the list refreshes.
        assertThrows(IllegalStateException::class.java) {
            probe.confirmsAbsence(allowed, allowed) { allowed + "Extract local module" }
        }
        assertFalse(probe.confirmsAbsence(allowed, emptyList()) { allowed })
        assertTrue(probe.confirmsAbsence(allowed, allowed) { allowed })
    }
}
