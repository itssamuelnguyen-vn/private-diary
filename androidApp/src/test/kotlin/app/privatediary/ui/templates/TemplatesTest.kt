package app.privatediary.ui.templates

import android.database.sqlite.SQLiteFullException
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.TemplateEntity
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionManager
import app.privatediary.ui.Calendar
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.FakeTemplateStore
import app.privatediary.ui.Home
import app.privatediary.ui.LeaveProtectedScreensOnLock
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Lock
import app.privatediary.ui.Search
import app.privatediary.ui.Settings
import app.privatediary.ui.Stats
import app.privatediary.ui.TemplateEdit
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.describeSaved
import app.privatediary.ui.editor.EditorScreen
import app.privatediary.ui.editor.EditorViewModel
import app.privatediary.ui.goTo
import app.privatediary.ui.resumeUnsavedText
import app.privatediary.ui.screenEntries
import app.privatediary.ui.testRecoveredTitle
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** SPEC 4.4, 4.15: the list of templates, writing and inserting one; a lock saves it and drops it from RAM. */
@RunWith(AndroidJUnit4::class)
class TemplatesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val store = FakeTemplateStore()
    private val registry = AutosaveRegistry()
    private val session = SessionManager(saveTimeoutMs = 300).apply { addSaveStep { registry.flushAll() } }
    private lateinit var nav: NavHostController
    private lateinit var vm: TemplateEditorViewModel
    private lateinit var saved: SavedStateHandle

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    private fun write(id: String?) {
        unlock()
        compose.setContent {
            nav = rememberNavController()
            LeaveProtectedScreensOnLock(nav, session)
            NavHost(nav, startDestination = Home) {
                composable<Home> { Text("home") }
                composable<Lock> { Text("lock") }
                // The lock clears the tabs out of sight too.
                composable<Calendar> { Text("calendar") }
                composable<Search> { Text("search") }
                composable<Stats> { Text("stats") }
                composable<Settings> { Text("settings") }
                composable<TemplateEdit> { entry ->
                    val route = entry.toRoute<TemplateEdit>()
                    vm = viewModel {
                        saved = createSavedStateHandle()
                        TemplateEditorViewModel(
                            route.id, store, registry, saved, Dispatchers.Unconfined, resumeUnsaved = route.unsaved,
                            recoveredName = ::testRecoveredTitle,
                        )
                    }
                    Themed { TemplateEditorScreen(vm, onDone = { nav.popBackStack() }) }
                }
            }
        }
        compose.runOnIdle { nav.navigate(TemplateEdit(id)) }
        compose.awaitIdleUntil { vm.loaded }
    }

    private fun lock() {
        compose.runOnUiThread { session.lock() }
        assertTrue(session.awaitCleanup(5_000))
    }

    @Test
    fun `the list adds, opens, moves and deletes`() {
        store.list = listOf(TemplateEntity("a", "Sáng", "một", 0), TemplateEntity("b", "", "## Tối", 1))
        val opened = mutableListOf<String?>()
        val list = TemplatesViewModel(store, Dispatchers.Unconfined)
        compose.setContent { Themed { TemplatesScreen(list, {}, opened::add) } }
        compose.onNodeWithTag(UiTags.TEMPLATE_NEW).performClick()
        compose.onNodeWithTag(UiTags.TEMPLATE_ITEM_PREFIX + "a").performClick()
        compose.runOnIdle { assertEquals(listOf(null, "a"), opened) }
        compose.onNodeWithTag(UiTags.TEMPLATE_DOWN_PREFIX + "a").performClick()
        compose.awaitIdleUntil { store.list.map { it.id } == listOf("b", "a") }
        compose.onNodeWithTag(UiTags.TEMPLATE_DELETE_PREFIX + "b").performClick()
        compose.runOnIdle { assertEquals(2, store.list.size, "deleted without asking") }
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { store.list.map { it.id } == listOf("a") }
    }

    @Test
    fun `a template typed right before a lock is created once, and leaves RAM`() {
        write(null)
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("BÍ MẬT mẫu") }
        compose.runOnIdle { assertFalse("BÍ MẬT" in describeSaved(saved.keys().associateWith { saved.get<Any>(it) })) }
        lock()
        assertEquals(listOf("BÍ MẬT mẫu"), store.list.map { it.body })
        assertEquals(emptyList(), registry.waiting)
        assertEquals("", vm.body.text.toString(), "the text is still in RAM")
        assertFalse(vm.body.undoState.canUndo)
    }

    @Test
    fun `a creation the lock cut short after the insert does not make a second template`() {
        write(null)
        store.afterWrite = { awaitCancellation() }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("mẫu mới") }
        lock()
        store.afterWrite = {}
        runBlocking { registry.flushAll() }
        assertEquals(listOf("mẫu mới"), store.list.map { it.body })
    }

    @Test
    fun `leaving a template before it is read does not empty it`() {
        store.list = listOf(TemplateEntity("a", "Sáng", "một", 0))
        val gate = CompletableDeferred<Unit>()
        store.beforeRead = { gate.await() }
        val vm = TemplateEditorViewModel(
            "a", store, registry, SavedStateHandle(), Dispatchers.Unconfined, recoveredName = ::testRecoveredTitle,
        )
        var left = false
        vm.saveAndLeave { left = true }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(left)
        assertEquals(listOf("một"), store.list.map { it.body })
        gate.complete(Unit)
    }

    @Test
    fun `a template the lock could not save comes back and is saved later`() {
        store.list = listOf(TemplateEntity("a", "Sáng", "cũ", 0))
        write("a")
        store.beforeWrite = { throw SQLiteFullException("test") }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("mới") }
        lock()
        assertEquals(1, registry.waiting.size)
        unlock()
        compose.runOnUiThread { nav.goTo(Home) }
        compose.waitForIdle()
        compose.runOnUiThread { runBlocking { resumeUnsavedText(nav, registry, Dispatchers.Unconfined) } }
        compose.waitForIdle()
        assertTrue(compose.runOnUiThread { nav.screenEntries().last().destination.route!!.contains("TemplateEdit") })
        compose.awaitIdleUntil { vm.loaded && vm.saveFailed }
        assertEquals("Sáng" to "mới", vm.name.text.toString() to vm.body.text.toString())
        store.beforeWrite = {}
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_RETRY).performClick()
        compose.awaitIdleUntil { !vm.saveFailed }
        assertEquals("mới", store.list.single().body)
    }

    /** BACKLOG: text the lock could not save never overwrites what was written to the template since. */
    @Test
    fun `text kept from a lock becomes a template of its own when the template changed meanwhile`() {
        store.list = listOf(TemplateEntity("a", "Sáng", "cũ", 0))
        write("a")
        store.beforeWrite = { throw SQLiteFullException("test") }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("mới") }
        lock()
        assertEquals(1, registry.waiting.size)
        store.list = listOf(TemplateEntity("a", "Sáng", "sửa ở chỗ khác", 0)) // changed while the text waited
        unlock()
        compose.runOnUiThread { nav.goTo(Home) }
        compose.waitForIdle()
        compose.runOnUiThread { runBlocking { resumeUnsavedText(nav, registry, Dispatchers.Unconfined) } }
        compose.waitForIdle()
        compose.awaitIdleUntil { vm.loaded && vm.saveFailed }
        store.beforeWrite = {}
        compose.onNodeWithTag(UiTags.EDITOR_SAVE_RETRY).performClick()
        compose.awaitIdleUntil { !vm.saveFailed }
        assertEquals("sửa ở chỗ khác", store.list.first { it.id == "a" }.body, "the other change is kept")
        val recovered = store.list.single { it.id != "a" }
        assertEquals(testRecoveredTitle("Sáng") to "mới", recovered.name to recovered.body)
        compose.awaitIdleUntil { vm.name.text.toString() == testRecoveredTitle("Sáng") }
    }

    /** Review 7b #5: half an emoji comes back from SQLite as U+FFFD; that is no change made by someone else. */
    @Test
    fun `half an emoji in a template never makes recovery copies`() {
        store.list = listOf(TemplateEntity("a", "Sáng", "cũ", 0))
        write("a")
        val half = "${Char(0xD83D)}"
        val replacement = "${Char(0xFFFD)}"
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("dán $half") }
        compose.waitForIdle()
        runBlocking { registry.flushAll() }
        compose.awaitIdleUntil { store.list.first().body == "dán $replacement" }
        compose.runOnIdle { vm.body.setTextAndPlaceCursorAtEnd("dán $half thêm") }
        compose.waitForIdle()
        runBlocking { registry.flushAll() }
        compose.awaitIdleUntil { store.list.any { it.body.endsWith("thêm") } }
        assertEquals(listOf("a"), store.list.map { it.id })
        assertEquals("dán $replacement thêm", store.list.single().body)
    }

    private fun editor(id: String?, entries: FakeEntryStore = FakeEntryStore()): EditorViewModel {
        store.list = listOf(TemplateEntity("a", "Sáng", "MẪU", 0))
        val editor = EditorViewModel(
            id, entries, FakeTagStore(), AutosaveRegistry(), SavedStateHandle(), FakePhotoActions(),
            io = Dispatchers.Unconfined, templateStore = store,
            recoveredTitle = ::testRecoveredTitle,
        )
        compose.setContent { Themed { EditorScreen(editor, NoPhotoLoader, onDone = {}) } }
        compose.awaitIdleUntil { editor.loaded }
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        return editor
    }

    @Test
    fun `a new entry takes a template where the cursor is`() {
        val editor = editor(null)
        compose.onNodeWithTag(UiTags.EDITOR_FAVORITE).performClick() // closes the menu
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("đầu cuối")
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInputSelection(TextRange(4))
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        compose.onNodeWithTag(UiTags.EDITOR_INSERT_TEMPLATE).performClick()
        compose.onNodeWithText("Sáng").performClick()
        compose.runOnIdle {
            assertEquals("đầu MẪUcuối", editor.body.text.toString())
            assertEquals(TextRange(7), editor.body.selection)
        }
    }

    @Test
    fun `an entry that exists is offered no template`() {
        val entries = FakeEntryStore()
        editor(runBlocking { entries.create(title = "", body = "cũ") }.id, entries)
        compose.onNodeWithTag(UiTags.EDITOR_FOCUS).assertExists()
        compose.onNodeWithTag(UiTags.EDITOR_INSERT_TEMPLATE).assertDoesNotExist()
    }
}
