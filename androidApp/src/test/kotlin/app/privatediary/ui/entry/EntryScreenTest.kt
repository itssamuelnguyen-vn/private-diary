package app.privatediary.ui.entry

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.isOnScreen
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SPEC 4.5, docs/design/android-ui.md section 5.4 (audit #1, #14, #19). */
@RunWith(AndroidJUnit4::class)
class EntryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)

    private fun entry(body: String = "- [x] Đi chợ\n- [ ] Gọi bà") = runBlocking {
        entries.create(title = "Họp", body = body, entryDate = LocalDate.of(2026, 12, 13), mood = 4)
    }

    private fun vm(id: String) = EntryViewModel(id, entries, tags, io = Dispatchers.Unconfined)

    @Test
    fun atTheLargestFontEveryActionStaysReachable() {
        val vm = vm(entry().id)
        compose.setContent { Themed(fontScale = 2f) { EntryScreen(vm, onEdit = {}, onBack = {}) } }
        compose.awaitIdleUntil { vm.entry != null }
        for (tag in listOf(UiTags.TOP_BAR_BACK, UiTags.VIEW_FAVORITE, UiTags.VIEW_EDIT, UiTags.TOP_BAR_MORE)) {
            assertTrue(compose.isOnScreen(tag), "$tag off screen at 200 %")
        }
    }

    @Test
    fun deleteAsksFirstAndTheQuestionSurvivesARecreation() {
        val e = entry()
        val vm = vm(e.id)
        var left = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { EntryScreen(vm, onEdit = {}, onBack = { left = true }) } }
        compose.awaitIdleUntil { vm.entry != null }
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        compose.onNodeWithTag(UiTags.VIEW_DELETE).performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { left }
        assertEquals(true, runBlocking { entries.get(e.id) }?.isDeleted)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun theDateIsLocalAndTasksAreBoxesNotBrackets() {
        val vm = vm(entry().id)
        compose.setContent { Themed { EntryScreen(vm, onEdit = {}, onBack = {}) } }
        compose.awaitIdleUntil { vm.entry != null }
        compose.onNodeWithText("Chủ Nhật, 13 tháng 12, 2026").assertExists()
        // The Markdown renderer parses off the composition: wait for the body before looking at the task boxes
        // (a slower CI machine checked too early).
        compose.awaitIdleUntil(timeoutMs = 10_000) {
            compose.onAllNodesWithContentDescription("Đã xong").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Đã xong").assertExists()
        compose.onNodeWithContentDescription("Chưa xong").assertExists()
        assertEquals(0, compose.onAllNodesWithText("[x]", substring = true).fetchSemanticsNodes().size)
    }
}
