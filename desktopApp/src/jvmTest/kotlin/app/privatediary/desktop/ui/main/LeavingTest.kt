package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.TestDesktop
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** SPEC 5.2 (review phase-3f-1 #2): a draft that cannot be saved is not left behind with what was typed. */
@OptIn(ExperimentalCoroutinesApi::class)
class LeavingTest {
    private val desktop = TestDesktop()
    private val vault = desktop.unlockedVault(randomPasswordText())
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val main = MainViewModel(desktop.env, vault, scope, dispatcher)

    /** The outbox refuses it: a character nobody can see. */
    private val badTag = "ẩn" + 0x200B.toChar() + "danh"

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun newDraft(title: String) = desktop.session.withOutbox { it.newDraft(content(title = title)).itemId }

    /** Opens a draft and types into it something that cannot be saved. */
    private fun openUnsavable(): String {
        val id = newDraft("Đang viết")
        main.select(id)
        dispatcher.scheduler.advanceUntilIdle()
        main.editor.edit(EditorChange.Title("Ba đoạn mới"))
        main.editor.edit(EditorChange.AddTag(badTag))
        return id
    }

    private fun assertStillOpen(id: String) {
        assertEquals(id, main.editor.state.value?.itemId)
        assertEquals("Ba đoạn mới", main.editor.state.value?.title)
        assertEquals(id, main.state.value.selectedId)
        assertTrue(main.leaving.kept.value, "nothing was said")
    }

    @Test
    fun `another draft is not opened over text that cannot be saved`() = runTest(dispatcher) {
        val other = newDraft("Bài khác")
        val id = openUnsavable()
        main.select(other)
        advanceUntilIdle()
        assertStillOpen(id)
        main.editor.edit(EditorChange.RemoveTag(badTag))
        main.select(other)
        advanceUntilIdle()
        assertEquals("Bài khác", main.editor.state.value?.title)
        assertFalse(main.leaving.kept.value)
        assertEquals("Ba đoạn mới", desktop.session.withOutbox { it.load(id) }.content.title)
    }

    @Test
    fun `a new draft is not started over text that cannot be saved`() = runTest(dispatcher) {
        val id = openUnsavable()
        main.newDraft()
        advanceUntilIdle()
        assertStillOpen(id)
    }

    @Test
    fun `the window closes at once when everything is saved`() = runTest(dispatcher) {
        main.select(newDraft("Đã lưu"))
        advanceUntilIdle()
        assertTrue(main.leaving.mayClose())
    }

    @Test
    fun `closing the window over unsaved text needs a second try`() = runTest(dispatcher) {
        val id = openUnsavable()
        assertFalse(main.leaving.mayClose())
        assertStillOpen(id)
        assertTrue(main.leaving.mayClose(), "the user was told, and closes it")
        // Saved in between: the next time it is refused once again.
        main.editor.edit(EditorChange.RemoveTag(badTag))
        assertTrue(main.leaving.mayClose())
        main.editor.edit(EditorChange.AddTag(badTag))
        assertFalse(main.leaving.mayClose())
    }
}
