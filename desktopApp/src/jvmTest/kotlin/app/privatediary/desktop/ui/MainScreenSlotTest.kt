package app.privatediary.desktop.ui

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.main.EditorChange
import app.privatediary.desktop.ui.main.MainViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * SPEC 5.2, 5.3 (review fix-discard-during-lock #2, #5): the lock's save step finishes the discards still pending and
 * always saves the editor's text, whatever the discards throw. Draft A is discarded but its discard still waits on
 * the IO queue; draft B is open with text typed after its last save; then the app locks.
 */
class MainScreenSlotTest {
    private val desktop = TestDesktop()
    private val vault = desktop.unlockedVault(randomPasswordText())
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val io = ManualIo(dispatcher.scheduler)
    private val slot = MainScreenSlot()

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun open(): MainViewModel = slot.open { reopenId, unsaved, discards ->
        MainViewModel(desktop.env, vault, scope, io.dispatcher, reopenId, unsaved, discards)
    }

    private fun newDraft(title: String, body: String): String =
        desktop.session.withOutbox { it.newDraft(content(title = title, body = body)).itemId }

    private fun storedIds(): List<String> = desktop.session.withOutbox { it.list() }.map { it.itemId }

    private fun storedBody(itemId: String): String = desktop.session.withOutbox { it.load(itemId) }.content.body

    private class Drafts(val discarded: String, val typed: String)

    /** A discarded with its discard pending, B open with [TYPED] not saved yet. */
    private fun discardPendingWhileTyping(): Drafts {
        val a = newDraft("A", "bài huỷ")
        val b = newDraft("B", "đã lưu")
        val m = open()
        io.settle()
        m.select(a)
        io.settle()
        m.requestDiscard()
        m.confirmDiscard()
        m.editor.open(desktop.session.withOutbox { it.load(b) })
        m.editor.edit(EditorChange.Body(TextFieldValue(TYPED)))
        assertTrue(a in storedIds(), "A's discard still waits")
        return Drafts(a, b)
    }

    /** The app locks: the screen is dropped, then the lock's save step runs with the outbox still open. */
    private fun lock() {
        val store = desktop.session.withOutbox { it }
        slot.drop()
        slot.saveStep(store)
    }

    /** After the unlock: B open again with the typed text. */
    private fun assertTypedDraftOpensAgain(drafts: Drafts): MainViewModel {
        val next = open()
        io.settle()
        assertEquals(drafts.typed, next.editor.state.value?.itemId)
        assertEquals(TYPED, next.editor.state.value?.body?.text)
        return next
    }

    @Test
    fun `a discard pending at the lock is done and the text typed in another draft is saved`() {
        val drafts = discardPendingWhileTyping()
        lock()
        assertEquals(listOf(drafts.typed), storedIds())
        assertEquals(TYPED, storedBody(drafts.typed))
        assertFalse(slot.holdsPendingDiscards)
        assertFalse(slot.holdsUnsavedText)
        val next = assertTypedDraftOpensAgain(drafts)
        assertEquals(listOf(drafts.typed), next.state.value.drafts.map { it.itemId })
    }

    @Test
    fun `the typed text is saved at the lock when the pending discard fails with a runtime error`() {
        val drafts = discardPendingWhileTyping()
        desktop.files.indexWriteError = { IllegalStateException("test: not an IOException") }
        lock()
        assertEquals(TYPED, storedBody(drafts.typed))
        assertTrue(drafts.discarded in storedIds(), "not discarded yet")
        assertTrue(slot.holdsPendingDiscards, "its id waits for the unlock")
        desktop.files.indexWriteError = null
        val next = assertTypedDraftOpensAgain(drafts)
        assertEquals(listOf(drafts.typed), storedIds(), "discarded after the unlock")
        assertFalse(next.discards.failed.value)
    }

    @Test
    fun `the typed text is saved at the lock when the pending discard throws an Error, which still goes up`() {
        val drafts = discardPendingWhileTyping()
        desktop.files.indexWriteError = { TestError() }
        val store = desktop.session.withOutbox { it }
        slot.drop()
        assertFailsWith<TestError> { slot.saveStep(store) }
        assertEquals(TYPED, storedBody(drafts.typed))
        assertTrue(slot.holdsPendingDiscards, "the discard's id waits for the unlock")
        desktop.files.indexWriteError = null
        assertTypedDraftOpensAgain(drafts)
        assertEquals(listOf(drafts.typed), storedIds(), "discarded after the unlock")
    }

    private class TestError : Error("test: an Error, not an Exception")

    private companion object {
        const val TYPED = "đã lưu và gõ thêm"
    }
}
