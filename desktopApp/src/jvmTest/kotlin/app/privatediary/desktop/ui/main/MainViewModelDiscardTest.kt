package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.ManualIo
import app.privatediary.desktop.ui.TestDesktop
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * SPEC 5.3 "Huỷ và khoá app" (review fix-discard-during-lock #1, #3): a draft whose confirmed discard is not done in
 * the outbox yet is never listed and never opened again; a discard is done once the draft's key left `index.bin`,
 * even when its files could not be deleted. The IO queue is run by hand so the discard can be kept waiting.
 */
class MainViewModelDiscardTest {
    private val desktop = TestDesktop()
    private val vault = desktop.unlockedVault(randomPasswordText())
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val io = ManualIo(dispatcher.scheduler)

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun main(reopenId: String? = null, unfinishedDiscards: Set<PendingDestroy> = emptySet()) =
        MainViewModel(
            desktop.env, vault, scope, io.dispatcher, reopenId = reopenId, unfinishedDiscards = unfinishedDiscards,
        )

    private fun newDraft(title: String): String =
        desktop.session.withOutbox { it.newDraft(content(title = title)).itemId }

    private fun storedIds(): List<String> = desktop.session.withOutbox { it.list() }.map { it.itemId }

    private fun MainViewModel.listedIds(): List<String> = state.value.drafts.map { it.itemId }

    /** [itemId] open, then its discard confirmed: the discard is the oldest IO task, not run yet. */
    private fun MainViewModel.confirmDiscardOf(itemId: String) {
        select(itemId)
        io.settle()
        requestDiscard()
        confirmDiscard()
    }

    private fun MainViewModel.assertNothingOpen() {
        assertNull(editor.state.value, "no draft open")
        assertNull(state.value.selectedId)
        assertFalse(state.value.selectedDamaged, "not shown as damaged")
    }

    @Test
    fun `a draft whose discard is pending leaves the list at once and a list read meanwhile does not bring it back`() {
        val gone = newDraft("Huỷ")
        val kept = newDraft("Giữ")
        val m = main()
        io.settle()
        m.confirmDiscardOf(gone)
        assertEquals(listOf(kept), m.listedIds(), "off the list as soon as it is confirmed")
        m.refresh()
        io.settle(held = 1)
        assertTrue(gone in storedIds(), "the discard still waits")
        assertEquals(listOf(kept), m.listedIds())
        io.settle()
        assertEquals(listOf(kept), storedIds())
        assertEquals(listOf(kept), m.listedIds())
    }

    @Test
    fun `a draft whose discard is pending cannot be opened`() {
        val gone = newDraft("Huỷ")
        newDraft("Giữ")
        val m = main()
        io.settle()
        m.confirmDiscardOf(gone)
        m.select(gone)
        io.settle(held = 1)
        assertTrue(gone in storedIds(), "the discard still waits")
        m.assertNothingOpen()
        io.settle()
        m.assertNothingOpen()
        assertFalse(gone in storedIds())
    }

    @Test
    fun `a draft whose discard the lock could not finish is not opened again after the unlock`() {
        val gone = newDraft("Huỷ")
        val m = main(reopenId = gone, unfinishedDiscards = setOf(PendingDestroy.Draft(gone)))
        io.settle(held = 1)
        assertTrue(gone in storedIds(), "the discard still waits")
        m.assertNothingOpen()
        assertEquals(emptyList(), m.listedIds())
        io.settle()
        m.assertNothingOpen()
        assertEquals(emptyList(), storedIds())
    }

    @Test
    fun `a discard whose files cannot be deleted is done, with no notice`() {
        val gone = newDraft("Huỷ")
        val kept = newDraft("Giữ")
        val m = main()
        io.settle()
        desktop.files.failingDeletes = true
        m.confirmDiscardOf(gone)
        io.settle()
        assertFalse(m.discards.failed.value, "no \"could not discard\" notice")
        assertEquals(listOf(kept), storedIds())
        assertEquals(listOf(kept), m.listedIds())
    }

    @Test
    fun `a discard the disk refuses without a lock is reported at once and the draft is listed again`() {
        val gone = newDraft("Huỷ")
        val kept = newDraft("Giữ")
        val m = main()
        io.settle()
        desktop.files.failing = true
        m.confirmDiscardOf(gone)
        io.settle()
        assertTrue(m.discards.failed.value, "the \"could not discard\" notice")
        assertFalse(m.discards.isPending(gone))
        assertEquals(setOf(gone, kept), m.listedIds().toSet(), "listed again")
        assertEquals(setOf(gone, kept), storedIds().toSet(), "still in the outbox")
        m.assertNothingOpen()
    }
}
