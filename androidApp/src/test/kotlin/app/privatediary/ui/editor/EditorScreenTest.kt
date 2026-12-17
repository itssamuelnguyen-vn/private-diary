package app.privatediary.ui.editor

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.isOnScreen
import app.privatediary.ui.testRecoveredTitle
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SPEC 4.4, 1.5, 9.1 on the JVM (Robolectric): back saves, focus mode, toolbar, IME flag, no saveable content. */
@RunWith(AndroidJUnit4::class)
class EditorScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)
    private val photos = FakePhotoActions()

    private fun vm(id: String?) =
        EditorViewModel(
            id, entries, tags, AutosaveRegistry(), SavedStateHandle(), photos, io = Dispatchers.Unconfined,
            recoveredTitle = ::testRecoveredTitle,
        )

    @Test
    fun backSavesBeforeLeaving() {
        val e = runBlocking { entries.create(title = "", body = "") }
        var left = false
        val vm = vm(e.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = { left = true }) }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("gõ rồi bấm back")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.awaitIdleUntil { left }
        assertEquals("gõ rồi bấm back", entries.rows[e.id]?.body)
    }

    @Test
    fun aNewTagOfMoreThan64CharactersIsNotAddedAndTheTextStays() {
        val vm = vm(runBlocking { entries.create(title = "t", body = "b") }.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performTextInput("a".repeat(65))
        compose.onNodeWithTag(UiTags.EDITOR_TAG_ERROR).assertExists()
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performImeAction()
        compose.waitForIdle()
        assertTrue(tags.tags.isEmpty())
        compose.onNodeWithTag(UiTags.EDITOR_TAG_ERROR).assertExists() // the text is still there to be shortened
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performTextReplacement("a".repeat(64))
        compose.onNodeWithTag(UiTags.EDITOR_TAG_ERROR).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performImeAction()
        compose.awaitIdleUntil { tags.tags.values.any { it.name.length == 64 } }
    }

    @Test
    fun aLongTagFromBeforeTheLimitCanStillBeAdded() {
        val old = runBlocking { tags.getOrCreate("b".repeat(80)) }
        val e = runBlocking { entries.create(title = "t", body = "b") }
        val vm = vm(e.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performTextInput("B".repeat(80))
        compose.onNodeWithTag(UiTags.EDITOR_TAG_ERROR).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.EDITOR_TAG_INPUT).performImeAction()
        compose.awaitIdleUntil { e.id to old.id in tags.links }
    }

    /** The comparison of the repository: Unicode form and case, as Locale.ROOT folds them (not String.equals). */
    @Test
    fun aLongTagFromBeforeTheLimitIsFoundAsTheRepositoryFindsIt() {
        val decomposed = java.text.Normalizer.normalize("ệ".repeat(70), java.text.Normalizer.Form.NFD)
        val old = runBlocking { tags.getOrCreate("ệ".repeat(70)) }
        val dotted = runBlocking { tags.getOrCreate("İ" + "x".repeat(69)) }
        val vm = vm(runBlocking { entries.create(title = "t", body = "b") }.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.waitForIdle()
        assertTrue(!vm.allTags.refuse(decomposed), "the same name in NFD")
        // equalsIgnoreCase finds the dotted capital I here; the repository does not, so a new tag would be created.
        assertTrue(vm.allTags.refuse("i" + "x".repeat(69)))
        assertTrue(old.id != dotted.id)
    }

    @Test
    fun focusModeHidesEverythingButTheText() {
        val vm = vm(runBlocking { entries.create(title = "t", body = "b") }.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_TOOLBAR).assertExists()
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        compose.onNodeWithTag(UiTags.EDITOR_FOCUS).performClick()
        for (tag in listOf(UiTags.EDITOR_TOOLBAR, UiTags.EDITOR_TITLE, UiTags.EDITOR_DATE, UiTags.EDITOR_TAG_INPUT)) {
            assertEquals(0, compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size, "$tag in focus mode")
        }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).assertExists()
        compose.onNodeWithTag(UiTags.EDITOR_FOCUS_EXIT).performClick()
        compose.onNodeWithTag(UiTags.EDITOR_TOOLBAR).assertExists()
    }

    @Test
    fun theDatePickerStaysOpenAcrossARecreation() {
        val vm = vm(runBlocking { entries.create(title = "", body = "") }.id)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { EditorScreen(vm, NoPhotoLoader, onDone = {}) } }
        compose.onNodeWithTag(UiTags.EDITOR_DATE).performClick()
        compose.onNodeWithTag(UiTags.DATE_PICKER).assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag(UiTags.DATE_PICKER).assertExists()
    }

    @Test
    fun atTheLargestFontTheDatePickerKeepsItsMonthArrowsInside() {
        val vm = vm(runBlocking { entries.create(title = "", body = "") }.id)
        compose.setContent { Themed(fontScale = 2f) { EditorScreen(vm, NoPhotoLoader, onDone = {}) } }
        compose.onNodeWithTag(UiTags.EDITOR_DATE).performClick()
        val picker = compose.onNodeWithTag(UiTags.DATE_PICKER).fetchSemanticsNode().boundsInRoot
        val arrows = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(UiTags.DATE_PICKER)))
            .fetchSemanticsNodes()
        assertTrue(arrows.isNotEmpty())
        for (node in arrows) {
            val b = node.boundsInRoot
            assertTrue(b.right <= picker.right + 1f && b.left >= picker.left - 1f, "a picker control sticks out: $b")
        }
    }

    @Test
    fun atTheLargestFontEveryActionIsReachable() {
        val vm = vm(runBlocking { entries.create(title = "t", body = "b") }.id)
        compose.setContent { Themed(fontScale = 2f) { EditorScreen(vm, NoPhotoLoader, onDone = {}) } }
        val actions = listOf(
            UiTags.EDITOR_BACK,
            UiTags.EDITOR_UNDO,
            UiTags.EDITOR_REDO,
            UiTags.EDITOR_PREVIEW,
            UiTags.TOP_BAR_MORE,
        )
        for (tag in actions) {
            assertTrue(compose.isOnScreen(tag), "$tag off screen at 200 %")
        }
        compose.onNodeWithTag(UiTags.EDITOR_TOOLBAR).performScrollToNode(hasTestTag(UiTags.TOOL_RULE))
        assertTrue(compose.isOnScreen(UiTags.TOOL_RULE), "the last format button cannot be reached")
    }

    @Test
    @Config(qualifiers = "+vi")
    fun moodsAreMoonsNamedForTalkBackAndToggle() {
        val vm = vm(runBlocking { entries.create(title = "", body = "") }.id)
        compose.setContent { Themed { EditorScreen(vm, NoPhotoLoader, onDone = {}) } }
        compose.onNodeWithContentDescription("Vui").performClick()
        compose.runOnIdle { assertEquals(4, vm.mood) }
        compose.onNodeWithContentDescription("Vui").assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(null, vm.mood) }
        for (tag in listOf(UiTags.TOOL_BOLD, UiTags.TOOL_LIST, UiTags.EDITOR_UNDO, UiTags.EDITOR_BACK)) {
            val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
            assertTrue(node.config.contains(SemanticsProperties.ContentDescription), "$tag has no description")
        }
    }

    @Test
    fun toolbarBoldsTheSelectionAndUndoRemovesIt() {
        val vm = vm(runBlocking { entries.create(title = "", body = "hôm nay") }.id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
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
        restoration.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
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
            EditorScreen(vm, NoPhotoLoader, onDone = {})
        }
        for (tag in listOf(UiTags.EDITOR_TITLE, UiTags.EDITOR_BODY, UiTags.EDITOR_TAG_INPUT)) {
            compose.onNodeWithTag(tag).performClick()
            compose.waitForIdle()
            val info = EditorInfo()
            compose.runOnUiThread { checkNotNull(checkNotNull(hostView).onCreateInputConnection(info)) }
            assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0, tag)
        }
    }

    @Test
    fun `the photo button is disabled once the entry has 20 photos`() {
        val id = runBlocking { entries.create(title = "t", body = "b") }.id
        photos.fill(id, 20)
        val vm = vm(id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        compose.onNodeWithTag(UiTags.TOOL_PHOTO).assertIsNotEnabled()
        assertEquals(0, vm.photos.left)
    }

    @Test
    fun `the photo button is enabled while the entry has room`() {
        val id = runBlocking { entries.create(title = "t", body = "b") }.id
        photos.fill(id, 19)
        val vm = vm(id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        compose.onNodeWithTag(UiTags.TOOL_PHOTO).assertIsEnabled()
        assertEquals(1, vm.photos.left)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `the strip shows the photos and removing one asks first`() {
        val id = runBlocking { entries.create(title = "t", body = "b") }.id
        photos.fill(id, 2)
        val vm = vm(id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        compose.onNodeWithText("2/20 ảnh").assertExists()
        compose.onNodeWithTag(UiTags.EDITOR_PHOTO_PREFIX + "1").assertExists()
        assertEquals(0, compose.onAllNodesWithTag(UiTags.EDITOR_PHOTO_PREFIX + "2").fetchSemanticsNodes().size)
        compose.onNodeWithTag(UiTags.EDITOR_PHOTO_REMOVE_PREFIX + "0").performClick()
        assertEquals(2, photos.photos.size, "removed without asking")
        compose.onNodeWithText("Bỏ ảnh 1 khỏi bài?", substring = true).assertExists()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { vm.photos.list.size == 1 }
        assertEquals(1, photos.photos.size)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `photos that cannot be listed are not shown as no photos`() {
        val id = runBlocking { entries.create(title = "t", body = "b") }.id
        photos.fill(id, 2)
        photos.listError = java.io.IOException("test")
        val vm = vm(id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        compose.onNodeWithText("Không đọc được danh sách ảnh của bài này.").assertExists()
        assertEquals(0, compose.onAllNodesWithTag(UiTags.EDITOR_PHOTO_COUNT).fetchSemanticsNodes().size)
        photos.listError = null
        compose.onNodeWithTag(UiTags.EDITOR_PHOTOS_LIST_RETRY).performClick()
        compose.awaitIdleUntil { vm.photos.list.size == 2 }
        compose.onNodeWithText("2/20 ảnh").assertExists()
        assertEquals(0, compose.onAllNodesWithTag(UiTags.EDITOR_PHOTOS_LIST_FAILED).fetchSemanticsNodes().size)
    }

    @Test
    fun `a new entry is created before its first photo`() {
        val vm = vm(null)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        vm.photos.add(listOf("content://picker/1"))
        compose.awaitIdleUntil { vm.photos.list.size == 1 }
        val entry = entries.rows.values.single()
        assertEquals(entry.id, photos.photos.single().entryId)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `photos refused for the limit are reported`() {
        val id = runBlocking { entries.create(title = "t", body = "b") }.id
        photos.fill(id, 19)
        val vm = vm(id)
        compose.setContent { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.awaitIdleUntil { vm.loaded }
        vm.photos.add(listOf("content://picker/1", "content://picker/2"))
        compose.awaitIdleUntil { vm.photos.list.size == 20 }
        compose.onNodeWithTag(UiTags.EDITOR_PHOTO_REPORT).assertExists()
        compose.onNodeWithText("1 ảnh không thêm vì mỗi bài có tối đa 20 ảnh.", substring = true).assertExists()
        compose.onNodeWithTag(UiTags.TOOL_PHOTO).assertIsNotEnabled()
    }
}
