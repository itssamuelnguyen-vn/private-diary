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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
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
                            route.id, entries, FakeTagStore(), registry, createSavedStateHandle(), FakePhotoActions(),
                            Dispatchers.Unconfined, resumeUnsaved = route.unsaved,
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
