package app.privatediary.desktop.ui

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.PackageStamp
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.main.EditorChange
import app.privatediary.desktop.ui.main.MainViewModel
import app.privatediary.desktop.ui.main.Shortcut
import java.nio.file.FileSystem
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface

/**
 * SPEC 5.2, 5.3 (review fix-discard-during-lock #2, #5): the lock's save step finishes the discards still pending and
 * always saves the editor's text, whatever the discards throw. Draft A is discarded but its discard still waits on
 * the IO queue; draft B is open with text typed after its last save; then the app locks. An image removed just
 * before a lock is removed by it the same way (SPEC 5.2).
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

    /** Draft "B" open in [m], with [TYPED] not saved yet. */
    private fun typeInB(m: MainViewModel): String {
        val b = newDraft("B", "đã lưu")
        m.select(b)
        io.settle()
        m.editor.edit(EditorChange.Body(TextFieldValue(TYPED)))
        return b
    }

    @Test
    fun `a lock while another draft is being opened still saves what was typed`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        m.select("gone") // asked for, not done yet
        slot.drop()
        io.settle()
        slot.saveStep(store)
        assertEquals(TYPED, storedBody(b))
    }

    @Test
    fun `text of a lock that ends late becomes a draft of its own when its draft was changed meanwhile`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        slot.drop()
        // The save step takes so long that the app is unlocked again, and the same draft edited.
        val next = open()
        io.settle()
        next.select(b)
        io.settle()
        next.editor.edit(EditorChange.Body(TextFieldValue("viết sau khi mở khoá")))
        next.onShortcut(Shortcut.SAVE)
        io.settle()
        desktop.files.failing = true
        slot.saveStep(store)
        desktop.files.failing = false
        io.settle()
        assertEquals("viết sau khi mở khoá", storedBody(b), "the newer text was overwritten")
        val copy = desktop.session.withOutbox { o -> o.list() }.single { it.itemId != b }
        assertEquals(S.RECOVERED_TITLE.format("B"), copy.title)
        assertEquals(TYPED, storedBody(copy.itemId))
        assertTrue(next.afterUnlock.recovered.value, "nothing was said")
        assertFalse(next.afterUnlock.restoreFailed.value)
    }

    @Test
    fun `text of a lock that ends late goes back into its draft when that did not change`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        slot.drop()
        val next = open()
        io.settle()
        desktop.files.failing = true
        slot.saveStep(store)
        desktop.files.failing = false
        io.settle()
        assertEquals(TYPED, storedBody(b))
        assertEquals(listOf(b), storedIds())
        assertFalse(next.afterUnlock.recovered.value)
    }

    /** A lock that could not save [TYPED], typed in "B"; returns the id of B. */
    private fun lockThatCannotSave(m: MainViewModel): String {
        val b = typeInB(m)
        desktop.files.failing = true
        lock()
        desktop.files.failing = false
        assertTrue(slot.holdsUnsavedText)
        return b
    }

    @Test
    fun `text a lock could not save survives another lock right after the unlock`() {
        val m = open()
        io.settle()
        val b = lockThatCannotSave(m)
        open() // nothing of it has run yet
        lock()
        assertEquals(TYPED, storedBody(b))
    }

    @Test
    fun `what is typed while the draft is saved or another one loads is not left behind`() {
        val a = newDraft("A", "bài kia")
        val m = open()
        io.settle()
        val b = typeInB(m)
        m.select(a)
        io.step() // B is saved
        m.editor.edit(EditorChange.Body(TextFieldValue("$TYPED, và thêm")))
        io.step() // saved again
        io.step() // the list is read; A is not open yet
        m.editor.edit(EditorChange.Body(TextFieldValue("$TYPED, và thêm nữa")))
        io.settle()
        assertEquals("$TYPED, và thêm nữa", storedBody(b))
        assertEquals(a, m.editor.state.value?.itemId)
    }

    @Test
    fun `text that comes late does not take the place of what is being written`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        slot.drop()
        val next = open()
        io.settle()
        next.newDraft()
        io.settle()
        next.editor.edit(EditorChange.Body(TextFieldValue("bài mới")))
        desktop.files.failing = true
        slot.saveStep(store)
        desktop.files.failing = false
        next.editor.edit(EditorChange.Body(TextFieldValue("bài mới, viết tiếp")))
        io.settle()
        assertEquals("bài mới, viết tiếp", next.editor.state.value?.body?.text)
        assertEquals(TYPED, storedBody(b))
    }

    @Test
    fun `text that comes late and cannot be written waits for the next lock`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        slot.drop()
        val next = open()
        io.settle()
        desktop.files.failing = true
        slot.saveStep(store)
        io.settle()
        assertTrue(next.afterUnlock.lateFailed.value, "nothing was said")
        desktop.files.failing = false
        lock()
        assertEquals(TYPED, storedBody(b))
        assertFalse(slot.holdsUnsavedText)
    }

    @Test
    fun `text that comes late does not bring back a draft the user discarded`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val store = desktop.session.withOutbox { it }
        slot.drop()
        val next = open()
        io.settle()
        next.select(b)
        io.settle()
        next.requestDiscard()
        next.confirmDiscard()
        io.settle()
        slot.saveStep(store)
        io.settle()
        assertEquals(emptyList(), storedIds())
    }

    @Test
    fun `text whose draft is gone after the unlock becomes a new draft`() {
        val m = open()
        io.settle()
        val b = lockThatCannotSave(m)
        desktop.session.withOutbox { it.discard(b) } // as after "create an empty outbox"
        val next = open()
        io.settle()
        assertEquals(listOf(TYPED), storedIds().map(::storedBody))
        assertEquals(setOf(S.RECOVERED_TITLE.format("B")), titles())
        assertFalse(next.afterUnlock.restoreFailed.value)
        assertTrue(next.afterUnlock.recovered.value)
    }

    @Test
    fun `half an emoji does not make a draft look changed`() {
        val b = newDraft("B", "đã lưu")
        val m = open()
        io.settle()
        m.select(b)
        io.settle()
        m.editor.edit(EditorChange.Body(TextFieldValue("cắt đôi " + 0xD83D.toChar())))
        m.onShortcut(Shortcut.SAVE)
        io.settle()
        m.editor.edit(EditorChange.Body(TextFieldValue(TYPED)))
        val store = desktop.session.withOutbox { it }
        slot.drop()
        val next = open()
        io.settle()
        desktop.files.failing = true
        slot.saveStep(store)
        desktop.files.failing = false
        io.settle()
        assertEquals(listOf(b), storedIds())
        assertEquals(TYPED, storedBody(b))
        assertFalse(next.afterUnlock.recovered.value)
    }

    /**
     * A lock whose save step hangs at the package of a "mark as sent" (a network drive that does not answer) before it
     * gets to the text typed in [m]. [end] lets it go on; by then its outbox is closed: it can save nothing.
     */
    private inner class StuckLock(m: MainViewModel) {
        private val gate = CountDownLatch(1)
        private val reached = CountDownLatch(1)
        private val store = desktop.session.withOutbox { it }
        private val thread = Thread { slot.saveStep(store) }

        init {
            val real = Files.createTempFile("pd-test", ".pdpkg")
            val stamp = checkNotNull(PackageStamp.of(real))
            val file = object : Path by real {
                override fun getFileSystem(): FileSystem {
                    if (Thread.currentThread() === thread) {
                        reached.countDown()
                        gate.await()
                    }
                    throw IllegalStateException("test: the drive is gone")
                }
            }
            Files.delete(real)
            m.discards.retry(listOf(PendingDestroy.Package(file, stamp)))
            slot.drop()
            thread.start()
            assertTrue(reached.await(WAIT_S, TimeUnit.SECONDS))
        }

        fun end() {
            desktop.files.failing = true
            gate.countDown()
            thread.join(TimeUnit.SECONDS.toMillis(WAIT_S))
            desktop.files.failing = false
            assertFalse(thread.isAlive)
        }
    }

    private fun titles(): Set<String> = desktop.session.withOutbox { it.list() }.map { it.title }.toSet()

    @Test
    fun `text of a lock that ends only after the next lock does not overwrite what was written in between`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val first = StuckLock(m)
        val between = open()
        io.settle()
        between.select(b)
        io.settle()
        between.editor.edit(EditorChange.Body(TextFieldValue("viết giữa hai lần khoá")))
        lock()
        assertTrue(slot.holdsUnsavedText, "the first lock has not said what became of its text")
        first.end()
        val next = open()
        io.settle()
        assertEquals("viết giữa hai lần khoá", storedBody(b))
        assertEquals("viết giữa hai lần khoá", next.editor.state.value?.body?.text, "B is open again")
        assertEquals(setOf("B", S.RECOVERED_TITLE.format("B")), titles())
        assertTrue(next.afterUnlock.recovered.value)
        assertFalse(slot.holdsUnsavedText)
    }

    @Test
    fun `text of a lock that ends only after the next lock does not bring back a draft discarded in between`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val first = StuckLock(m)
        val between = open()
        io.settle()
        between.select(b)
        io.settle()
        between.requestDiscard()
        between.confirmDiscard()
        io.settle()
        lock()
        first.end()
        open()
        io.settle()
        assertEquals(emptyList(), storedIds())
    }

    @Test
    fun `late text and the open draft, both refused at a lock, are both saved after the unlock`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val first = StuckLock(m)
        val between = open()
        io.settle()
        between.select(b)
        io.settle()
        between.editor.edit(EditorChange.Body(TextFieldValue("viết tiếp")))
        first.end()
        desktop.files.failing = true
        io.settle()
        lock()
        desktop.files.failing = false
        open()
        io.settle()
        assertEquals("viết tiếp", storedBody(b))
        val copy = desktop.session.withOutbox { o -> o.list() }.single { it.itemId != b }
        assertEquals(TYPED, storedBody(copy.itemId))
    }

    @Test
    fun `late text with a tag the outbox refuses is kept without its tags`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        m.editor.edit(EditorChange.AddTag("ẩn" + 0x200B.toChar() + "danh"))
        val first = StuckLock(m)
        val next = open()
        io.settle()
        first.end()
        io.settle()
        assertEquals("đã lưu", storedBody(b))
        val copy = desktop.session.withOutbox { o -> o.list() }.single { it.itemId != b }
        assertEquals(TYPED, storedBody(copy.itemId))
        assertFalse(next.afterUnlock.lateFailed.value)
        assertTrue(next.afterUnlock.recovered.value)
    }

    @Test
    fun `a copy made by the lock itself is told after the unlock`() {
        val m = open()
        io.settle()
        val b = typeInB(m)
        val first = StuckLock(m)
        val between = open()
        io.settle()
        between.select(b)
        io.settle()
        between.editor.edit(EditorChange.Body(TextFieldValue("viết tiếp")))
        first.end()
        lock() // before the screen came to write it
        assertEquals("viết tiếp", storedBody(b))
        assertEquals(setOf("B", S.RECOVERED_TITLE.format("B")), titles())
        assertTrue(open().afterUnlock.recovered.value)
    }

    /** A saved draft with one JPEG image, open in [m]; returns (draft id, image id). */
    private fun openDraftWithImage(m: MainViewModel): Pair<String, String> {
        val surface = Surface.makeRasterN32Premul(8, 8)
        surface.canvas.clear(0xFF3366CC.toInt())
        val jpeg = checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG)).bytes
        val id = newDraft("Ảnh", "có ảnh")
        val att = desktop.session.withOutbox { it.addAttachment(id, jpeg, "image/jpeg", 8, 8) }.id
        m.select(id)
        io.settle()
        assertEquals(listOf(att), m.editor.state.value?.attachments?.map { it.id })
        return id to att
    }

    private fun storedImages(itemId: String): List<String> =
        desktop.session.withOutbox { it.load(itemId) }.attachments.map { it.id }

    @Test
    fun `an image removed just before the lock leaves the editor at once and is removed by the lock`() {
        val m = open()
        io.settle()
        val (id, att) = openDraftWithImage(m)
        m.attachments.remove(att)
        assertEquals(emptyList(), m.editor.state.value?.attachments, "gone from the editor at once")
        assertFalse(att in m.attachments.thumbnails.value)
        assertEquals(listOf(att), storedImages(id), "the outbox has not done it yet")
        lock()
        assertEquals(emptyList(), storedImages(id))
        assertFalse(slot.holdsPendingDiscards)
        val next = open()
        io.settle()
        assertEquals(id, next.editor.state.value?.itemId)
        assertEquals(emptyList(), next.editor.state.value?.attachments)
    }

    @Test
    fun `an image removal the lock could not finish is done after the unlock and the image never comes back`() {
        val m = open()
        io.settle()
        val (id, att) = openDraftWithImage(m)
        m.attachments.remove(att)
        desktop.files.failing = true
        lock()
        // The dropped screen's own try (queued before the lock) runs and fails too; only the next screen goes on.
        io.settle()
        assertEquals(listOf(att), storedImages(id), "the disk refused")
        assertTrue(slot.holdsPendingDiscards, "kept for the unlock")
        desktop.files.failing = false
        val next = open()
        io.settle(held = 1)
        assertEquals(listOf(att), storedImages(id), "the removal still waits")
        assertEquals(emptyList(), next.editor.state.value?.attachments, "not shown while its removal waits")
        io.settle()
        assertEquals(emptyList(), storedImages(id))
        assertEquals(emptyList(), next.editor.state.value?.attachments)
        assertFalse(next.discards.imageFailed.value)
    }

    @Test
    fun `an image removal still failing after the unlock shows the image again with a notice`() {
        val m = open()
        io.settle()
        val (id, att) = openDraftWithImage(m)
        m.attachments.remove(att)
        desktop.files.failing = true
        lock()
        val next = open()
        io.settle()
        assertTrue(next.discards.imageFailed.value, "the \"could not remove the image\" notice")
        assertEquals(listOf(att), next.editor.state.value?.attachments?.map { it.id }, "shown again")
        assertEquals(listOf(att), storedImages(id))
        assertFalse(next.discards.failed.value, "no draft failed")
    }

    private class TestError : Error("test: an Error, not an Exception")

    private companion object {
        const val TYPED = "đã lưu và gõ thêm"
        const val WAIT_S = 10L
    }
}
