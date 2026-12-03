package app.privatediary.ui.editor

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.4, 1.5, 9.1 on the JVM (Robolectric): back saves, focus mode, toolbar, IME flag, no saveable content. */
@RunWith(AndroidJUnit4::class)
class EditorScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)

    private fun vm(id: String?) =
        EditorViewModel(id, entries, tags, AutosaveRegistry(), SavedStateHandle(), io = Dispatchers.Unconfined)

    @Test
    fun backSavesBeforeLeaving() {
        val e = runBlocking { entries.create(title = "", body = "") }
        var left = false
        val vm = vm(e.id)
        compose.setContent { EditorScreen(vm, onDone = { left = true }) }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("gõ rồi bấm back")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.awaitIdleUntil { left }
        assertEquals("gõ rồi bấm back", entries.rows[e.id]?.body)
    }

    @Test
    fun focusModeHidesEverythingButTheText() {
        val vm = vm(runBlocking { entries.create(title = "t", body = "b") }.id)
        compose.setContent { EditorScreen(vm, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_TOOLBAR).assertExists()
        compose.onNodeWithTag(UiTags.EDITOR_FOCUS).performClick()
        for (tag in listOf(UiTags.EDITOR_TOOLBAR, UiTags.EDITOR_TITLE, UiTags.EDITOR_DATE, UiTags.EDITOR_TAG_INPUT)) {
            assertEquals(0, compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size, "$tag in focus mode")
        }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).assertExists()
    }

    @Test
    fun toolbarBoldsTheSelectionAndUndoRemovesIt() {
        val vm = vm(runBlocking { entries.create(title = "", body = "hôm nay") }.id)
        compose.setContent { EditorScreen(vm, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInputSelection(TextRange(4, 7))
        compose.onNodeWithTag(UiTags.TOOL_BOLD).performClick()
        compose.runOnIdle { assertEquals("hôm **nay**", vm.body.text.toString()) }
        compose.onNodeWithTag(UiTags.EDITOR_UNDO).performClick()
        compose.runOnIdle { assertEquals("hôm nay", vm.body.text.toString()) }
    }

    @Test
    fun textSurvivesRecreationWithoutAnySaveableContent() {
        val vm = vm(runBlocking { entries.create(title = "", body = "") }.id)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { EditorScreen(vm, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("không nằm trong saved state")
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals("không nằm trong saved state", vm.body.text.toString()) }
    }

    @Test
    fun everyEditorFieldAsksTheKeyboardNotToLearn() {
        val vm = vm(runBlocking { entries.create(title = "", body = "") }.id)
        var hostView: View? = null
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            EditorScreen(vm, onDone = {})
        }
        for (tag in listOf(UiTags.EDITOR_TITLE, UiTags.EDITOR_BODY, UiTags.EDITOR_TAG_INPUT)) {
            compose.onNodeWithTag(tag).performClick()
            compose.waitForIdle()
            val info = EditorInfo()
            compose.runOnUiThread { checkNotNull(checkNotNull(hostView).onCreateInputConnection(info)) }
            assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0, tag)
        }
    }
}
