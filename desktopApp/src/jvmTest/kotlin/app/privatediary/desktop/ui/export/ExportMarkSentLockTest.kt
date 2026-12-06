package app.privatediary.desktop.ui.export

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.MainScreenSlot
import app.privatediary.desktop.ui.ManualIo
import app.privatediary.desktop.ui.TestDesktop
import app.privatediary.desktop.ui.main.EditorChange
import app.privatediary.desktop.ui.main.MainViewModel
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * SPEC 5.4 "Đánh dấu đã gửi" and SPEC 5.3 "Huỷ và khoá app": once the user confirmed, the drafts still Ready at their
 * exported revision are destroyed and the package deleted, even when the app locks before the outbox did it; what the
 * lock cannot finish is done after the unlock, and reported if it still fails. A draft changed since the export is
 * kept. The IO queue is run by hand so the confirmed work can be kept waiting until the lock.
 */
class ExportMarkSentLockTest {
    private val desktop = TestDesktop()
    private val vault = desktop.unlockedVault(randomPasswordText())
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val io = ManualIo(dispatcher.scheduler)
    private val slot = MainScreenSlot()
    private val target = desktop.base.resolve("goi.pdpkg")

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun open(): MainViewModel = slot.open { reopenId, unsaved, discards ->
        MainViewModel(desktop.env, vault, scope, io.dispatcher, reopenId, unsaved, discards)
    }.also { io.settle() }

    private fun readyDraft(title: String): String = desktop.session.withOutbox { store ->
        store.newDraft(content(title = title)).itemId.also { store.markReady(it) }
    }

    private fun storedIds(): Set<String> = desktop.session.withOutbox { it.list() }.map { it.itemId }.toSet()

    private fun MainViewModel.listedIds(): Set<String> = state.value.drafts.map { it.itemId }.toSet()

    /** Exports the Ready drafts to [target] and asks "mark as sent?" (the package is to be deleted too). */
    private fun MainViewModel.exportAndAsk() {
        export.export(target, randomPasswordText())
        io.settle()
        assertTrue(target.exists(), "exported")
        export.prepareMarkSent()
        io.settle()
        assertTrue(checkNotNull(export.markSent.value).deletePackage)
    }

    /** The app locks: the screen is dropped, then the lock's save step runs with the outbox still open. */
    private fun lock() {
        val store = desktop.session.withOutbox { it }
        slot.drop()
        slot.saveStep(store)
    }

    @Test
    fun `drafts marked as sent just before the lock are destroyed by the lock, and the package deleted`() {
        val a = readyDraft("A")
        val b = readyDraft("B")
        val m = open()
        m.exportAndAsk()
        m.export.confirmMarkSent()
        assertNull(m.export.markSent.value, "the question closes at once")
        assertEquals(setOf(a, b), storedIds(), "the outbox has not done it yet")
        assertEquals(emptySet(), m.listedIds(), "off the list at once")
        lock()
        assertEquals(emptySet(), storedIds())
        assertFalse(target.exists(), "the package is deleted")
        assertFalse(slot.holdsPendingDiscards)
        val next = open()
        assertEquals(emptySet(), next.listedIds())
        assertFalse(next.discards.failed.value)
    }

    @Test
    fun `a mark as sent the lock could not finish is done after the unlock`() {
        val a = readyDraft("A")
        val b = readyDraft("B")
        val m = open()
        m.exportAndAsk()
        m.export.confirmMarkSent()
        desktop.files.failing = true
        lock()
        assertEquals(setOf(a, b), storedIds(), "the disk refused")
        assertTrue(slot.holdsPendingDiscards, "kept for the unlock")
        desktop.files.failing = false
        val next = open()
        assertEquals(emptySet(), storedIds())
        assertEquals(emptySet(), next.listedIds())
        assertFalse(next.discards.failed.value)
    }

    @Test
    fun `a mark as sent still failing after the unlock is reported and the drafts are listed again`() {
        val a = readyDraft("A")
        val b = readyDraft("B")
        val m = open()
        m.exportAndAsk()
        m.export.confirmMarkSent()
        desktop.files.failing = true
        lock()
        val next = open()
        assertTrue(next.discards.failed.value, "the \"could not discard\" notice")
        assertEquals(setOf(a, b), next.listedIds())
        assertEquals(setOf(a, b), storedIds())
        assertFalse(slot.holdsPendingDiscards)
    }

    @Test
    fun `a draft open with text typed since the export is kept, the others are destroyed`() {
        val a = readyDraft("A")
        readyDraft("B")
        val m = open()
        m.select(a)
        io.settle()
        m.exportAndAsk()
        m.editor.edit(EditorChange.Body(TextFieldValue("gõ sau khi xuất")))
        m.export.confirmMarkSent()
        assertEquals(a, m.editor.state.value?.itemId, "still open")
        lock()
        assertEquals(setOf(a), storedIds())
        assertEquals("gõ sau khi xuất", desktop.session.withOutbox { it.load(a) }.content.body)
        val next = open()
        assertEquals(a, next.editor.state.value?.itemId)
    }

    @Test
    fun `the editor lets go at once of a draft marked as sent`() {
        val a = readyDraft("A")
        val m = open()
        m.select(a)
        io.settle()
        m.exportAndAsk()
        m.export.confirmMarkSent()
        assertNull(m.editor.state.value)
        assertNull(m.state.value.selectedId)
        io.settle()
        assertEquals(emptySet(), storedIds())
        assertNull(m.editor.state.value)
    }

    @Test
    fun `a package that cannot be deleted is tried again after the unlock, then reported`() {
        val a = readyDraft("A")
        val m = open()
        m.exportAndAsk()
        m.export.confirmMarkSent()
        // Windows refuses to delete a read-only file; the attribute changes neither the size nor the time (the stamp).
        Files.setAttribute(target, "dos:readonly", true)
        try {
            lock()
            assertEquals(emptySet(), storedIds(), "the draft is destroyed")
            assertTrue(target.exists())
            assertTrue(slot.holdsPendingDiscards, "the package is kept for the unlock")
            val next = open()
            assertTrue(target.exists())
            assertTrue(next.discards.packageFailed.value, "the \"could not delete the package\" notice")
            assertFalse(next.discards.failed.value, "no draft failed")
            assertFalse(a in next.listedIds())
        } finally {
            Files.setAttribute(target, "dos:readonly", false)
        }
    }
}
