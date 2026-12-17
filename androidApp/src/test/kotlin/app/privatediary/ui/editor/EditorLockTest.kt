package app.privatediary.ui.editor

import android.database.sqlite.SQLiteFullException
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.EntryDraft
import app.privatediary.data.toDraft
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionManager
import app.privatediary.ui.Calendar
import app.privatediary.ui.Editor
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.Home
import app.privatediary.ui.LeaveProtectedScreensOnLock
import app.privatediary.ui.Lock
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Search
import app.privatediary.ui.Settings
import app.privatediary.ui.Stats
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.goTo
import app.privatediary.ui.resumeUnsavedText
import app.privatediary.ui.screenEntries
import app.privatediary.ui.testRecoveredTitle
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * SPEC 4.4, 6.6: what was typed just before a lock is never lost. The real session, autosave registry, navigation and
 * editor, wired as in the app (installDataLayer, AppNavHost); only the database is a fake, which can fail.
 */
@RunWith(AndroidJUnit4::class)
class EditorLockTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val entries = FakeEntryStore()
    private val registry = AutosaveRegistry()
    private val photos = FakePhotoActions()
    private val session = SessionManager(saveTimeoutMs = 300).apply { addSaveStep { registry.flushAll() } }
    private lateinit var nav: NavHostController
    private lateinit var vm: EditorViewModel

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    private fun start() {
        unlock()
        compose.setContent {
            nav = rememberNavController()
            LeaveProtectedScreensOnLock(nav, session)
            NavHost(nav, startDestination = Home) {
                composable<Home> { Text("home") }
                composable<Editor> { entry ->
                    val route = entry.toRoute<Editor>()
                    vm = viewModel {
                        EditorViewModel(
                            route.id, entries, FakeTagStore(), registry, createSavedStateHandle(), photos,
                            Dispatchers.Unconfined, resumeUnsaved = route.unsaved,
                            recoveredTitle = ::testRecoveredTitle,
                        )
                    }
                    Themed { EditorScreen(vm, NoPhotoLoader, onDone = { nav.popBackStack() }) }
                }
                composable<Lock> { Text("lock") }
                composable<Calendar> { Text("calendar") }
                composable<Search> { Text("search") }
                composable<Stats> { Text("stats") }
                composable<Settings> { Text("settings") }
            }
        }
        compose.waitForIdle()
    }

    private fun edit(id: String?) {
        compose.runOnUiThread { nav.navigate(Editor(id)) }
        compose.awaitIdleUntil { vm.loaded }
    }

    /** Types and locks at once; [seen]: whether the editor has had time to notice the typing. */
    private fun typeAndLock(text: String, seen: Boolean = true) {
        if (seen) {
            compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd(text) }
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(entries.saves.isEmpty(), "saved already: the test does not lock before the autosave")
            compose.runOnUiThread { session.lock() }
        } else {
            compose.runOnUiThread {
                vm.body.setTextAndPlaceCursorAtEnd(text)
                session.lock()
            }
        }
        assertTrue(session.awaitCleanup(5_000))
    }

    /** What AppNavHost does after an unlock. */
    private fun unlockAndResume() {
        unlock()
        compose.runOnUiThread { nav.goTo(Home) }
        compose.waitForIdle()
        compose.runOnUiThread { runBlocking { resumeUnsavedText(nav, registry, Dispatchers.Unconfined) } }
        compose.waitForIdle()
    }

    private fun onEditor() = compose.runOnUiThread { nav.screenEntries().last().destination.route!!.contains("Editor") }

    private fun existing() = runBlocking { entries.create(title = "", body = "cũ") }.id

    @Test
    fun `text typed less than two seconds before the lock is saved and leaves RAM`() {
        start()
        val id = existing()
        edit(id)
        typeAndLock("gõ ngay trước khi khoá")
        assertEquals("gõ ngay trước khi khoá", entries.rows[id]?.body)
        assertEquals(emptyList(), registry.waiting)
    }

    @Test
    fun `even the last key, which the editor has not noticed yet, is saved`() {
        start()
        val id = existing()
        edit(id)
        typeAndLock("phím cuối", seen = false)
        assertEquals("phím cuối", entries.rows[id]?.body)
    }

    @Test
    fun `a new entry never saved before is created by the lock, once`() {
        start()
        edit(null)
        typeAndLock("bài mới")
        assertEquals(listOf("bài mới"), entries.rows.values.map { it.body })
    }

    @Test
    fun `text the lock could not save is saved right after the unlock, without opening the editor`() {
        start()
        val id = existing()
        edit(id)
        entries.beforeWrite = { throw SQLiteFullException("test") }
        typeAndLock("giữ lại")
        assertEquals("cũ", entries.rows[id]?.body)
        assertEquals(1, registry.waiting.size, "the text was dropped")
        entries.beforeWrite = {}
        unlockAndResume()
        assertEquals("giữ lại", entries.rows[id]?.body)
        assertEquals(emptyList(), registry.waiting)
        assertFalse(onEditor())
    }

    @Test
    fun `a save that outlives the time limit of the lock keeps the text`() {
        start()
        val id = existing()
        edit(id)
        entries.beforeWrite = { awaitCancellation() }
        typeAndLock("ghi quá chậm")
        assertEquals(1, registry.waiting.size)
        entries.beforeWrite = {}
        unlockAndResume()
        assertEquals("ghi quá chậm", entries.rows[id]?.body)
    }

    @Test
    fun `text that still cannot be saved comes back in the editor, which says so and saves it later`() {
        start()
        edit(null)
        entries.beforeWrite = { throw SQLiteFullException("test") }
        typeAndLock("bài mới chưa lưu được")
        unlockAndResume()
        assertTrue(onEditor())
        compose.awaitIdleUntil { vm.loaded && vm.saveFailed }
        assertEquals("bài mới chưa lưu được", vm.body.text.toString())
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_FAILED).assertExists()
        assertTrue(vm.fromBeforeLock)
        // It survives another lock too.
        compose.runOnUiThread { session.lock() }
        assertTrue(session.awaitCleanup(5_000))
        unlockAndResume()
        compose.awaitIdleUntil { vm.loaded && vm.saveFailed }
        entries.beforeWrite = {}
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_RETRY).performClick()
        compose.awaitIdleUntil { !vm.saveFailed }
        assertEquals(listOf("bài mới chưa lưu được"), entries.rows.values.map { it.body })
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_FAILED).assertDoesNotExist()
    }

    @Test
    fun `a creation the lock cut short after the insert does not make a second entry`() {
        start()
        edit(null)
        entries.afterWrite = { awaitCancellation() }
        typeAndLock("bài mới, ghi chậm")
        entries.afterWrite = {}
        unlockAndResume()
        assertEquals(listOf("bài mới, ghi chậm"), entries.rows.values.map { it.body })
        assertEquals(emptyList(), registry.waiting)
    }

    /** The lock could not save "chữ chờ"; after the unlock the entry is changed before the text is tried again. */
    private fun changedWhileWaiting(title: String): String {
        start()
        val id = runBlocking { entries.create(title = title, body = "cũ", entryDate = LocalDate.of(2026, 12, 1)) }.id
        edit(id)
        entries.beforeWrite = { throw SQLiteFullException("test") }
        typeAndLock("chữ chờ")
        entries.beforeWrite = {}
        runBlocking {
            entries.save(EntryDraft(id, "2026-12-01", title, "viết thêm sau khi mở khoá", null, isFavorite = false))
        }
        return id
    }

    @Test
    fun `waiting text never overwrites an entry that was changed since, it becomes an entry of its own`() {
        val id = changedWhileWaiting("Đi chợ")
        unlockAndResume()
        assertEquals("viết thêm sau khi mở khoá", entries.rows[id]?.body, "the newer text was overwritten")
        val copy = entries.rows.values.single { it.id != id }
        assertEquals("chữ chờ", copy.body)
        assertEquals("Bản khôi phục: Đi chợ", copy.title)
        assertEquals("2026-12-01", copy.entryDate)
        assertEquals(emptyList(), registry.waiting)
        assertFalse(onEditor(), "the user is told, not asked")
        assertTrue(registry.recovered.value)
        // Once: nothing more is written later.
        runBlocking { registry.flushAll() }
        assertEquals(2, entries.rows.size)
    }

    @Test
    fun `an entry without a title gives a recovered one without its name`() {
        val id = changedWhileWaiting("")
        unlockAndResume()
        assertEquals("Bản khôi phục", entries.rows.values.single { it.id != id }.title)
    }

    @Test
    fun `waiting text of an entry that was deleted meanwhile is kept too`() {
        val id = changedWhileWaiting("Đi chợ")
        runBlocking { entries.moveToTrash(id) }
        unlockAndResume()
        assertEquals("viết thêm sau khi mở khoá", entries.rows[id]?.body)
        assertEquals(listOf("chữ chờ"), entries.rows.values.filterNot { it.isDeleted }.map { it.body })
    }

    @Test
    fun `a copy the lock cut short is not made twice`() {
        val id = changedWhileWaiting("Đi chợ")
        unlock()
        // The new entry is written, but the save is cancelled before it hears of it.
        entries.afterWrite = { throw CancellationException("test") }
        runBlocking { runCatching { registry.flushAll() } }
        entries.afterWrite = {}
        runBlocking { registry.flushAll() }
        assertEquals(listOf("chữ chờ"), entries.rows.values.filter { it.id != id }.map { it.body })
        assertEquals(emptyList(), registry.waiting)
    }

    @Test
    fun `text the lock saved without hearing of it is not taken for a change by someone else`() {
        start()
        val id = existing()
        edit(id)
        entries.afterWrite = { awaitCancellation() }
        typeAndLock("ghi xong, báo chậm")
        entries.afterWrite = {}
        unlockAndResume()
        assertEquals(listOf("ghi xong, báo chậm"), entries.rows.values.map { it.body })
        assertFalse(registry.recovered.value)
    }

    @Test
    fun `a copy that could not be written either keeps its name in the editor that shows it again`() {
        val id = changedWhileWaiting("Đi chợ")
        entries.beforeWrite = { if (entries.rows.size > 0 && entries.changedSeen) throw SQLiteFullException("test") }
        unlockAndResume()
        assertTrue(onEditor())
        compose.awaitIdleUntil { vm.loaded && vm.saveFailed }
        entries.beforeWrite = {}
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_RETRY).performClick()
        compose.awaitIdleUntil { !vm.saveFailed }
        val copy = entries.rows.values.single { it.id != id }
        assertEquals("Bản khôi phục: Đi chợ", copy.title)
        assertEquals("Bản khôi phục: Đi chợ", vm.title.text.toString())
        assertTrue(registry.recovered.value, "the user is not told")
    }

    @Test
    fun `an open editor whose entry changes goes on with the recovered one`() {
        start()
        val id = changedInTheOpenEditor()
        val copy = entries.rows.values.single { it.id != id }
        assertEquals("Bản khôi phục: Đi chợ", vm.title.text.toString())
        assertEquals(emptyList(), vm.photos.list, "the photos of the old entry could be removed from here")
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("đang gõ thêm") }
        compose.onNodeWithTag(UiTags.EDITOR_BACK).performClick()
        compose.waitForIdle()
        assertEquals("đang gõ thêm", entries.rows[copy.id]?.body)
        assertEquals("Bản khôi phục: Đi chợ", entries.rows[copy.id]?.title)
        assertEquals("nơi khác sửa", entries.rows[id]?.body)
        assertEquals(2, entries.rows.size)
    }

    private fun changedInTheOpenEditor(): String {
        val id = runBlocking { entries.create(title = "Đi chợ", body = "cũ") }.id
        photos.fill(id, 2)
        edit(id)
        compose.awaitIdleUntil { vm.photos.list.size == 2 }
        runBlocking {
            entries.save(entries.rows.getValue(id).toDraft().copy(body = "nơi khác sửa"))
        }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("đang gõ") }
        compose.runOnIdle { vm.retrySave() }
        compose.waitForIdle()
        runBlocking { registry.flushAll() }
        compose.waitForIdle()
        return id
    }

    @Test
    fun `leaving with text that cannot be saved asks first`() {
        start()
        val id = existing()
        edit(id)
        entries.beforeWrite = { throw SQLiteFullException("test") }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("chưa lưu") }
        compose.onNodeWithTag(UiTags.EDITOR_BACK).performClick()
        compose.awaitIdleUntil { vm.saveFailed }
        assertTrue(onEditor(), "left although nothing was saved")
        compose.onNodeWithTag(UiTags.EDITOR_BACK).performClick()
        compose.onNodeWithTag(UiTags.EDITOR_STAY).performClick()
        assertTrue(onEditor())
        compose.onNodeWithTag(UiTags.EDITOR_BACK).performClick()
        compose.onNodeWithTag(UiTags.EDITOR_LEAVE_UNSAVED).performClick()
        compose.waitForIdle()
        assertFalse(onEditor())
        assertEquals(emptyList(), registry.waiting, "text the user dropped is kept")
        assertEquals("cũ", entries.rows[id]?.body)
    }
}
