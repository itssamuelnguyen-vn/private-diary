package app.privatediary.ui.editor

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.TagEntity
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.testRecoveredTitle
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith

/** SPEC 4.4 editor logic: content from the database (never saved state), autosave, save before leaving. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class EditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)
    private val registry = AutosaveRegistry()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(id: String?, saved: SavedStateHandle = SavedStateHandle()) =
        EditorViewModel(
            id, entries, tags, registry, saved, FakePhotoActions(), io = dispatcher,
            recoveredTitle = ::testRecoveredTitle,
        )
            .also { advanceUntilIdle() }

    private fun type(state: androidx.compose.foundation.text.input.TextFieldState, text: String) {
        state.setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun aNewEntryFromTheCalendarIsAboutThatDay() = runTest(dispatcher) {
        val day = LocalDate.of(2026, 12, 1)
        val vm = EditorViewModel(
            null, entries, tags, registry, SavedStateHandle(), FakePhotoActions(), dispatcher, initialDate = day,
            recoveredTitle = ::testRecoveredTitle,
        )
        advanceUntilIdle()
        type(vm.title, "viết bù")
        vm.saveAndLeave { }
        advanceUntilIdle()
        assertEquals("2026-12-01", entries.rows.values.single().entryDate)
    }

    @Test
    fun loadsTheEntryFromTheStoreAndSavesTwoSecondsAfterTyping() = runTest(dispatcher) {
        val e = entries.create(title = "Ngày", body = "Một")
        val vm = vm(e.id)
        assertEquals("Ngày", vm.title.text.toString())
        assertEquals("Một", vm.body.text.toString())
        assertFalse(vm.body.undoState.canUndo, "loading is not an undoable edit")
        type(vm.body, "Một hai ba")
        runCurrent()
        advanceTimeBy(1_900)
        runCurrent()
        assertTrue(entries.saves.isEmpty())
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Một hai ba", entries.rows[e.id]?.body)
        assertEquals(4, vm.wordCount)
    }

    @Test
    fun leavingSavesAtOnce() = runTest(dispatcher) {
        val e = entries.create(title = "", body = "")
        val vm = vm(e.id)
        type(vm.body, "chữ cuối")
        runCurrent()
        var left = false
        vm.saveAndLeave { left = true }
        advanceUntilIdle()
        assertTrue(left)
        assertEquals("chữ cuối", entries.rows[e.id]?.body)
    }

    @Test
    fun aNewEntryIsCreatedAtTheFirstTextAndOnlyItsIdGoesToSavedState() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val vm = vm(null, saved)
        vm.saveAndLeave { }
        advanceUntilIdle()
        assertTrue(entries.rows.isEmpty(), "leaving an untouched new entry leaves nothing")
        type(vm.title, "Bài mới")
        runCurrent()
        vm.saveAndLeave { }
        advanceUntilIdle()
        val created = entries.rows.values.single()
        assertEquals("Bài mới", created.title)
        assertEquals(created.id, saved.get<String>(EditorViewModel.KEY_ENTRY_ID))
        assertEquals(setOf(EditorViewModel.KEY_ENTRY_ID), saved.keys(), "no content in saved state")
    }

    @Test
    fun recreatedEditorReloadsFromTheDatabase() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val first = vm(null, saved)
        type(first.body, "đã tự lưu")
        runCurrent()
        advanceTimeBy(2_100)
        runCurrent()
        // Process death: a new ViewModel with only the saved state.
        val again = vm(null, SavedStateHandle(mapOf(EditorViewModel.KEY_ENTRY_ID to saved.get<String>("entry_id"))))
        assertEquals("đã tự lưu", again.body.text.toString())
    }

    @Test
    fun metadataAndTags() = runTest(dispatcher) {
        val e = entries.create(title = "t", body = "b")
        val vm = vm(e.id)
        vm.changeMood(4)
        vm.changeDate(LocalDate.of(2025, 1, 2))
        vm.toggleFavorite()
        Snapshot.sendApplyNotifications()
        vm.addTag("Gia đình")
        vm.addTag("gia đình")
        advanceUntilIdle()
        vm.saveAndLeave { }
        advanceUntilIdle()
        val row = assertNotNull(entries.rows[e.id])
        assertEquals(4, row.mood)
        assertEquals("2025-01-02", row.entryDate)
        assertTrue(row.isFavorite)
        assertEquals(listOf("Gia đình"), vm.tags.map { it.name })
        vm.removeTag(vm.tags.single())
        advanceUntilIdle()
        assertTrue(tags.tagsOf(e.id).isEmpty())
        vm.changeMood(null)
        assertNull(vm.mood)
    }

    @Test
    fun `a lock while the editor asks the database neither crashes nor loses the text`() = runTest(dispatcher) {
        val e = entries.create(title = "", body = "")
        // Each place the editor asks for tags; an exception nobody caught fails this test when it ends.
        val calls = listOf<(EditorViewModel) -> Unit>(
            { it.addTag("nhà") },
            { it.removeTag(TagEntity("t9", "x")) },
        )
        for ((i, call) in calls.withIndex()) {
            tags.beforeQuery = {}
            val vm = vm(e.id)
            type(vm.body, "gõ $i")
            runCurrent()
            tags.beforeQuery = { throw SessionLockedException() }
            call(vm)
            val screens = ViewModelStore().apply { put("editor", vm) }
            runCurrent()
            screens.clear()
            registry.flushAll()
            assertEquals("gõ $i", entries.rows[e.id]?.body)
        }
        vm(e.id) // and while it loads
    }

    @Test
    fun `a full phone while a tag is added or removed neither crashes nor drops the text`() = runTest(dispatcher) {
        val tag = tags.getOrCreate("nhà")
        for (call in listOf<(EditorViewModel) -> Unit>({ it.addTag("mới") }, { it.removeTag(tag) })) {
            val e = entries.create(title = "", body = "cũ")
            val vm = vm(e.id)
            tags.beforeWrite = { throw SQLiteFullException("test") }
            entries.beforeWrite = { throw SQLiteFullException("test") }
            type(vm.body, "chưa lưu được")
            runCurrent()
            call(vm)
            runCurrent() // an exception nobody caught fails this test when it ends
            assertEquals("chưa lưu được", vm.body.text.toString())
            assertTrue(vm.tagFailed, "the user is not told")
            tags.beforeWrite = {}
            entries.beforeWrite = {}
            registry.flushAll()
            assertEquals("chưa lưu được", entries.rows[e.id]?.body)
            ViewModelStore().apply { put("editor", vm) }.clear()
        }
    }

    @Test
    fun `a new entry on a full phone keeps its text when a tag is added`() = runTest(dispatcher) {
        val vm = vm(null)
        entries.beforeWrite = { throw SQLiteFullException("test") }
        type(vm.body, "bài mới")
        runCurrent()
        vm.addTag("nhà")
        runCurrent()
        assertEquals("bài mới", vm.body.text.toString())
        entries.beforeWrite = {}
        registry.flushAll()
        assertEquals(listOf("bài mới"), entries.rows.values.map { it.body })
        ViewModelStore().apply { put("editor", vm) }.clear()
    }

    @Test
    fun `leaving before the entry is read writes nothing`() = runTest(dispatcher) {
        val e = entries.create(title = "Đi chợ", body = "rau")
        val vm = EditorViewModel(
            e.id, entries, tags, registry, SavedStateHandle(), FakePhotoActions(), io = dispatcher,
            recoveredTitle = ::testRecoveredTitle,
        )
        var left = false
        vm.saveAndLeave { left = true }
        advanceUntilIdle()
        assertTrue(left)
        assertEquals(listOf("rau"), entries.rows.values.map { it.body }, "an empty entry was made")
        assertFalse(registry.recovered.value)
        ViewModelStore().apply { put("editor", vm) }.clear()
    }

    @Test
    fun `an entry that cannot be read is told, and nothing is written over it`() = runTest(dispatcher) {
        val e = entries.create(title = "Đi chợ", body = "rau")
        tags.beforeQuery = { throw SQLiteException("test") }
        val vm = vm(e.id)
        assertTrue(vm.loadFailed)
        vm.saveAndLeave { }
        advanceUntilIdle()
        ViewModelStore().apply { put("editor", vm) }.clear()
        registry.flushAll()
        assertEquals(listOf("rau"), entries.rows.values.map { it.body })
    }

    @Test
    fun `the text and its undo history leave RAM with the editor`() = runTest(dispatcher) {
        val vm = vm(null)
        type(vm.title, "tiêu đề")
        type(vm.body, "nội dung")
        ViewModelStore().apply { put("editor", vm) }.clear()
        assertEquals("", vm.title.text.toString() + vm.body.text.toString())
        assertFalse(vm.body.undoState.canUndo)
        registry.flushAll()
        assertEquals(listOf("nội dung"), entries.rows.values.map { it.body })
    }

    @Test
    fun undoAndRedo() = runTest(dispatcher) {
        val vm = vm(entries.create(title = "", body = "").id)
        type(vm.body, "a")
        type(vm.body, "ab")
        vm.body.undoState.undo()
        assertEquals("a", vm.body.text.toString())
        vm.body.undoState.redo()
        assertEquals("ab", vm.body.text.toString())
    }

    @Test
    fun theSaverIsRegisteredForTheLockAndRemovedWhenCleared() = runTest(dispatcher) {
        val e = entries.create(title = "", body = "")
        val vm = vm(e.id)
        type(vm.body, "trước khi khoá")
        runCurrent()
        registry.flushAll() // what the lock does before closing the database
        assertEquals("trước khi khoá", entries.rows[e.id]?.body)
        ViewModelStore().apply { put("editor", vm) }.clear()
        type(vm.body, "sau")
        runCurrent()
        registry.flushAll()
        assertEquals("trước khi khoá", entries.rows[e.id]?.body)
    }
}
