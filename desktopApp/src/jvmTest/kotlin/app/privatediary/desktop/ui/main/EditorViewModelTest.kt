package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.ui.TestDesktop
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * SPEC 5.2 autosave on the real (encrypted) outbox: 2 seconds after the last edit, on demand, and by the lock's save
 * step, so nothing typed before a lock is lost; a new draft is created exactly once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {
    private val desktop = TestDesktop()
    private val pw = randomPasswordText()
    private val vault = desktop.unlockedVault(pw)
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private var changes = 0
    private val editor = EditorViewModel(desktop.session, scope, dispatcher, desktop.env.zone, desktop.env.today) {
        changes++
    }

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun drafts() = desktop.session.withOutbox { it.list() }

    @Test
    fun `an edit is saved 2 seconds after the last keystroke, not before`() = runTest(dispatcher) {
        editor.startNew()
        editor.edit(EditorChange.Title("Sáng nay"))
        advanceTimeBy(EditorViewModel.AUTOSAVE_DELAY_MS - 1)
        runCurrent()
        assertEquals(emptyList(), drafts())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("Sáng nay"), drafts().map { it.title })
        assertEquals(SaveStatus.SAVED, editor.state.value?.saveStatus)
        assertNotNull(editor.state.value?.itemId)
    }

    @Test
    fun `typing again restarts the delay`() = runTest(dispatcher) {
        editor.startNew()
        editor.edit(EditorChange.Title("a"))
        advanceTimeBy(1_500)
        editor.edit(EditorChange.Title("ab"))
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(emptyList(), drafts())
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("ab"), drafts().map { it.title })
    }

    @Test
    fun `text typed just before a lock is saved by the lock`() = runTest(dispatcher) {
        desktop.session.addSaveStep(editor::saveForLock)
        editor.startNew()
        editor.edit(EditorChange.Body(TextFieldValue("chữ cuối cùng")))
        desktop.session.lock(LockReason.IDLE)
        editor.onLocked()
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        val id = drafts().single().itemId
        assertEquals("chữ cuối cùng", desktop.session.withOutbox { it.load(id) }.content.body)
    }

    @Test
    fun `overlapping saves create the new draft only once`() = runTest(dispatcher) {
        editor.startNew()
        editor.edit(EditorChange.Title("một lần"))
        val a = async { editor.save() }
        val b = async { editor.save() }
        assertEquals(a.await() ?: b.await(), b.await() ?: a.await())
        assertEquals(1, drafts().size)
    }

    @Test
    fun `closing the pane tells which draft it was`() = runTest(dispatcher) {
        editor.startNew()
        assertEquals(null, editor.clear())
        editor.startNew()
        editor.edit(EditorChange.Title("vừa tạo"))
        val id = editor.save()
        assertEquals(id, editor.clear())
    }

    @Test
    fun `Ctrl+Enter saves, marks Ready, and again goes back to Draft`() = runTest(dispatcher) {
        editor.startNew()
        editor.edit(EditorChange.Title("gửi đi"))
        editor.toggleReady()
        runCurrent()
        assertEquals(DraftState.READY, editor.state.value?.draftState)
        assertEquals(DraftState.READY, drafts().single().state)
        editor.toggleReady()
        runCurrent()
        assertEquals(DraftState.DRAFT, drafts().single().state)
    }

    @Test
    fun `a draft the phone would refuse is not saved and the text stays on screen`() = runTest(dispatcher) {
        editor.startNew()
        editor.edit(EditorChange.Title("có tag lạ"))
        editor.edit(EditorChange.AddTag("ẩn\u200Bdanh"))
        editor.save()
        assertEquals(SaveStatus.FAILED, editor.state.value?.saveStatus)
        assertEquals("có tag lạ", editor.state.value?.title)
        assertEquals(emptyList(), drafts())
    }
}
