package app.privatediary.desktop.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.AutoLock
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.desktop.security.SessionState
import app.privatediary.desktop.security.SystemEvent
import app.privatediary.desktop.ui.main.MainViewModel
import app.privatediary.desktop.ui.main.SaveStatus
import app.privatediary.desktop.ui.main.Shortcut
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import org.junit.Rule

/**
 * SPEC 5.2, 5.5 (review phase-5c-ui #1): a lock drops every reference to the drafts (list, excerpts, tags, the open
 * draft), after the lock's save step wrote what was typed; the unlock reads the open draft back from the outbox.
 * Text the lock could not save stays in RAM, is saved at the next unlock, and stays in the editor if that fails too.
 * The session cleans up on its own thread, as in the app.
 */
class LockDropsContentTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule, TestDesktop(asyncCleanup = true))
    private val pw = randomPasswordText()

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS)
        app.desktop.close()
    }

    private val main: MainViewModel get() = checkNotNull(app.controller.mainScreenModel)

    private fun setUp() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
    }

    /** A new draft with [title] and [body], typed and not saved yet (the autosave waits 2 s after the last key). */
    private fun type(title: String, body: String) {
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.TITLE).performTextInput(title)
        rule.onNodeWithTag(UiTags.BODY).performTextInput(body)
    }

    private fun lockAndWait() {
        app.desktop.session.lock(LockReason.IDLE)
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS), "the lock's cleanup finished")
    }

    private fun unlock() = typeAndUnlock(wait = true)

    private fun typeAndUnlock(wait: Boolean) {
        rule.onNodeWithTag(UiTags.PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.UNLOCK).performClick()
        if (wait) app.waitFor(UiTags.MAIN_SCREEN)
    }

    private fun storedTitles(): List<String> = app.desktop.session.withOutbox { it.list() }.map { it.title }

    /**
     * BACKLOG: a lock that falls between the check of the session and the opening of the main screen. The hook holds
     * the unlock right there until the lock on the other thread is under way: without the guard it runs whole and the
     * main screen opens on a locked session; with it, its listener waits and drops the screen just opened.
     */
    @Test
    fun `a lock while the main screen opens ends on the lock screen, holding nothing`() {
        setUp()
        lockAndWait()
        val hookRan = CountDownLatch(1)
        val locker = AtomicReference<Thread>()
        app.controller.beforeMainOpens = {
            val t = thread { app.desktop.session.lock(LockReason.IDLE) }
            locker.set(t)
            val end = System.currentTimeMillis() + CLEANUP_WAIT_MS
            while (System.currentTimeMillis() < end &&
                !(app.desktop.session.state.value == SessionState.LOCKED && t.state in STOPPED)
            ) {
                Thread.sleep(POLL_MS)
            }
            hookRan.countDown()
        }
        val before = app.controller.screen.value
        typeAndUnlock(wait = false)
        assertTrue(hookRan.await(CLEANUP_WAIT_MS, TimeUnit.MILLISECONDS), "the unlock reached the main screen")
        locker.get().join(CLEANUP_WAIT_MS)
        app.waitUntil {
            val now = app.controller.screen.value
            now !== before && now is Screen.Lock && app.controller.mainScreenModel == null
        }
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS))
        app.controller.beforeMainOpens = {}
    }

    @Test
    fun `after a lock the controller holds nothing of the drafts`() {
        setUp()
        type("Bí mật", "nội dung riêng")
        app.waitUntil { main.state.value.drafts.any { it.title == "Bí mật" } } // autosaved, listed with its excerpt
        val old = main
        old.export.open(old.state.value.drafts)
        lockAndWait()
        assertNull(app.controller.mainScreenModel, "no main screen while locked")
        assertFalse(app.controller.holdsUnsavedText, "the lock saved the text: nothing kept for the next unlock")
        assertTrue(old.state.value.drafts.isEmpty(), "list (titles, excerpts, tags) dropped")
        assertNull(old.editor.state.value, "open draft dropped")
        assertTrue(old.export.state.value.ready.isEmpty(), "export dialog dropped")
        assertTrue(old.attachments.thumbnails.value.isEmpty(), "thumbnails dropped")
    }

    @Test
    fun `text typed just before the auto-lock is there after the unlock, read from the outbox`() {
        setUp()
        type("Gõ dở", "chưa kịp tự lưu")
        lockAndWait()
        assertNull(app.controller.mainScreenModel)
        unlock()
        app.waitUntil { main.editor.state.value?.title == "Gõ dở" }
        assertEquals("chưa kịp tự lưu", main.editor.state.value?.body?.text)
        assertEquals(SaveStatus.SAVED, main.editor.state.value?.saveStatus)
        assertEquals(listOf("Gõ dở"), storedTitles(), "written by the lock's save step")
    }

    @Test
    fun `text the lock could not save is kept, saved at the unlock, or kept in the editor with a notice`() {
        setUp()
        type("Đĩa đầy", "chữ không được mất")
        app.desktop.files.failing = true
        lockAndWait()
        assertTrue(app.controller.holdsUnsavedText, "kept in RAM for the next unlock")

        // Still failing at the unlock: the text is back in the editor, unsaved, with a notice that stays.
        unlock()
        app.waitFor(UiTags.RESTORE_FAILED)
        assertEquals("Đĩa đầy", main.editor.state.value?.title)
        assertEquals("chữ không được mất", main.editor.state.value?.body?.text)
        assertEquals(SaveStatus.FAILED, main.editor.state.value?.saveStatus)
        assertFalse(app.controller.holdsUnsavedText, "handed to the editor")
        rule.onNodeWithTag(UiTags.RESTORE_FAILED).assertIsDisplayed()

        // The disk works again: the next save writes it.
        app.desktop.files.failing = false
        rule.runOnIdle { main.onShortcut(Shortcut.SAVE) }
        app.waitUntil { main.editor.state.value?.saveStatus == SaveStatus.SAVED }
        assertEquals(listOf("Đĩa đầy"), storedTitles())
    }

    @Test
    fun `text a sleep notice could not save in time is kept and saved at the unlock`() {
        // Owner 2026-12-18 (PR #154): on a sleep notice the save gets 0.8 s only; text it cuts short is never lost.
        setUp()
        type("Gập máy", "chữ gõ dở lúc máy ngủ")
        app.desktop.files.slowWritesMs = SLOW_DISK_MS
        AutoLock(app.desktop.session, MonotonicClock.SYSTEM).onSystemEvent(SystemEvent.SUSPEND)
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS), "the lock's cleanup finished")
        app.waitUntil { app.controller.holdsUnsavedText } // not written: the sleep did not wait for the slow disk
        app.desktop.files.slowWritesMs = 0L
        unlock()
        app.waitUntil { main.editor.state.value?.saveStatus == SaveStatus.SAVED }
        assertEquals("chữ gõ dở lúc máy ngủ", main.editor.state.value?.body?.text)
        assertEquals(listOf("Gập máy"), storedTitles())
    }

    @Test
    fun `text the lock could not save is saved at the next unlock when the disk works again`() {
        setUp()
        type("Lần sau", "lưu khi mở khoá")
        app.desktop.files.failing = true
        lockAndWait()
        app.desktop.files.failing = false
        unlock()
        app.waitUntil { main.editor.state.value?.saveStatus == SaveStatus.SAVED }
        assertEquals("lưu khi mở khoá", main.editor.state.value?.body?.text)
        assertEquals(listOf("Lần sau"), storedTitles())
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.RESTORE_FAILED)).fetchSemanticsNodes().isEmpty())
    }

    /** A draft already in the outbox, with more text typed since its last save (the lock's save step writes it). */
    private fun savedDraftWithUnsavedText(title: String) {
        type(title, "đã lưu")
        app.waitUntil { main.editor.state.value?.saveStatus == SaveStatus.SAVED }
        rule.onNodeWithTag(UiTags.BODY).performTextInput(" và gõ thêm")
        app.waitUntil { main.editor.state.value?.saveStatus == SaveStatus.UNSAVED }
    }

    private fun openDiscardQuestion() {
        rule.onNodeWithTag(UiTags.MORE_MENU).performClick()
        app.waitFor(UiTags.DISCARD)
        rule.onNodeWithTag(UiTags.DISCARD).performClick()
        app.waitFor(UiTags.DISCARD_DIALOG)
    }

    /** After the unlock: nothing open, no error shown, and [title] neither listed nor in the outbox. */
    private fun assertDiscardedForGood(title: String) {
        assertNull(main.editor.state.value, "no draft open")
        assertNull(main.state.value.selectedId)
        assertFalse(main.state.value.selectedDamaged, "not shown as damaged")
        assertFalse(app.controller.holdsUnsavedText, "no text kept for a later save")
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.RESTORE_FAILED)).fetchSemanticsNodes().isEmpty(), "no error")
        assertFalse(title in storedTitles(), "the discarded draft is not in the outbox")
        assertTrue(main.state.value.drafts.none { it.title == title }, "the discarded draft is not listed")
    }

    @Test
    fun `a draft discarded just before the lock stays discarded when the lock comes first`() {
        setUp()
        savedDraftWithUnsavedText("Huỷ rồi khoá")
        openDiscardQuestion()
        // Confirm, then Ctrl+L in the same event: the lock runs before the discard reaches the outbox.
        rule.runOnIdle {
            main.confirmDiscard()
            app.desktop.session.lock(LockReason.USER)
        }
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS))
        unlock()
        rule.waitForIdle()
        assertDiscardedForGood("Huỷ rồi khoá")
        lockAndWait()
        unlock()
        rule.waitForIdle()
        assertDiscardedForGood("Huỷ rồi khoá")
    }

    @Test
    fun `a draft discarded just before the lock is not written back by the lock's save step`() {
        setUp()
        savedDraftWithUnsavedText("Huỷ xong mới khoá")
        openDiscardQuestion()
        // Confirm; the discard starts on the UI thread and moves to the IO thread. The next UI event then holds the
        // UI thread until the discard is done in the outbox, and locks: the screen has not been cleared yet, so the
        // editor still holds the unsaved text when the lock's save step runs.
        val discardedBeforeLock = AtomicBoolean(false)
        rule.runOnIdle {
            main.confirmDiscard()
            SwingUtilities.invokeLater {
                val deadline = System.currentTimeMillis() + CLEANUP_WAIT_MS
                while ("Huỷ xong mới khoá" in storedTitles() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(POLL_MS)
                }
                discardedBeforeLock.set("Huỷ xong mới khoá" !in storedTitles())
                app.desktop.session.lock(LockReason.USER)
            }
        }
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(discardedBeforeLock.get(), "discarded in the outbox before the lock")
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS))
        unlock()
        rule.waitForIdle()
        assertDiscardedForGood("Huỷ xong mới khoá")
        lockAndWait()
        unlock()
        rule.waitForIdle()
        assertDiscardedForGood("Huỷ xong mới khoá")
    }

    /** Confirms the discard of the open draft with the disk failing, and locks in the same event (lock first). */
    private fun discardThenLockWithTheDiskFailing() {
        rule.runOnIdle {
            app.desktop.files.failing = true
            main.confirmDiscard()
            app.desktop.session.lock(LockReason.USER)
        }
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS))
        assertTrue(app.controller.holdsPendingDiscards, "the id waits for the next unlock")
    }

    @Test
    fun `a discard the lock could not finish is done at the next unlock`() {
        setUp()
        savedDraftWithUnsavedText("Thử lại")
        openDiscardQuestion()
        discardThenLockWithTheDiskFailing()
        app.desktop.files.failing = false
        unlock()
        app.waitUntil { "Thử lại" !in storedTitles() }
        rule.waitForIdle()
        assertFalse(app.controller.holdsPendingDiscards)
        assertDiscardedForGood("Thử lại")
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.DISCARD_FAILED)).fetchSemanticsNodes().isEmpty(), "no notice")
    }

    @Test
    fun `a discard still failing after the unlock lists the draft again with a notice`() {
        setUp()
        savedDraftWithUnsavedText("Vẫn lỗi")
        openDiscardQuestion()
        discardThenLockWithTheDiskFailing()
        unlock()
        app.waitFor(UiTags.DISCARD_FAILED)
        app.waitUntil { main.state.value.drafts.any { it.title == "Vẫn lỗi" } }
        assertFalse(app.controller.holdsPendingDiscards, "handed to the screen")
        assertNull(main.editor.state.value, "listed, not opened")
        assertEquals(listOf("Vẫn lỗi"), storedTitles(), "not destroyed: still in the outbox")

        // The disk works again: the notice closes, and the draft can be discarded from the list.
        app.desktop.files.failing = false
        rule.onNodeWithTag(UiTags.DISCARD_FAILED_DISMISS).performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.DISCARD_FAILED)).fetchSemanticsNodes().isEmpty())
        val id = main.state.value.drafts.single { it.title == "Vẫn lỗi" }.itemId
        rule.runOnIdle { main.select(id) }
        app.waitUntil { main.editor.state.value?.title == "Vẫn lỗi" }
        openDiscardQuestion()
        rule.onNodeWithTag(UiTags.DISCARD_CONFIRM).performClick()
        app.waitUntil { "Vẫn lỗi" !in storedTitles() }
    }

    @Test
    fun `a lock while the discard question is open drops the question and keeps the draft`() {
        setUp()
        savedDraftWithUnsavedText("Còn nguyên")
        openDiscardQuestion()
        lockAndWait()
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.DISCARD_DIALOG)).fetchSemanticsNodes().isEmpty())
        unlock()
        app.waitUntil { main.editor.state.value?.title == "Còn nguyên" }
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.DISCARD_DIALOG)).fetchSemanticsNodes().isEmpty(), "no question")
        assertFalse(main.state.value.confirmDiscard)
        assertEquals("đã lưu và gõ thêm", main.editor.state.value?.body?.text)
        assertEquals(listOf("Còn nguyên"), storedTitles())
    }

    private companion object {
        const val CLEANUP_WAIT_MS = 10_000L

        /** Longer than the save of a sleep notice ([AutoLock.SUSPEND_SAVE_MS]). */
        const val SLOW_DISK_MS = 1_500L

        /** The lock thread is waiting on the guard, or has ended. */
        val STOPPED = setOf(Thread.State.BLOCKED, Thread.State.WAITING, Thread.State.TERMINATED)
        const val POLL_MS = 10L
    }
}
