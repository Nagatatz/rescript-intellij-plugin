package com.rescript.test

import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching
import com.intellij.codeInsight.intention.impl.IntentionListStep
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** Exercise popup identity and late rows without launching IDEA. */
class IntentionPopupProbeTest {
    private val file = mock(VirtualFile::class.java)
    private val step = mock(IntentionListStep::class.java)

    private fun popup(target: VirtualFile): ListPopup =
        mock(ListPopup::class.java).also {
            val psi = mock(PsiFile::class.java)
            val intentions = if (target === file) step else mock(IntentionListStep::class.java)
            `when`(psi.virtualFile).thenReturn(target)
            `when`(intentions.psiFile).thenReturn(psi)
            `when`(it.isVisible).thenReturn(true)
            `when`(it.listStep).thenReturn(intentions)
        }

    @Test
    fun ignoresOtherEditorsAndListsAlreadyOpenBeforeTheAction() {
        val old = popup(file)
        val other = popup(mock(VirtualFile::class.java))
        val current = popup(file)
        val probe = IntentionPopupProbe(file, listOf(old))
        assertNull(probe.current(listOf(other)))
        assertNull(probe.current(listOf(old, other)))
        assertSame(current, probe.current(listOf(old, other, current)))
        assertNull(probe.current(listOf(current, popup(file))))
    }

    @Test
    fun aLateLspItemInvalidatesTheNativeOnlyList() {
        val probe = IntentionPopupProbe(file, emptyList())
        val popup = popup(file)
        val native = listOf(mock(IntentionActionWithTextCaching::class.java))
        val withLsp = native + mock(IntentionActionWithTextCaching::class.java)
        `when`(step.values).thenReturn(native)
        assertFalse(probe.complete(popup, native, "1"))
        `when`(step.values).thenReturn(withLsp)
        assertFalse(probe.complete(popup, native, "1"))
        assertFalse(probe.complete(popup, withLsp, "1"))
        assertFalse(probe.complete(popup, withLsp, null))
        assertFalse(probe.complete(popup, withLsp, "2"))
        assertTrue(probe.complete(popup, withLsp, "2"))
        assertFalse(probe.complete(popup, withLsp, "3"))
        assertFalse(probe.complete(popup(file), withLsp, "3"))
    }
}
