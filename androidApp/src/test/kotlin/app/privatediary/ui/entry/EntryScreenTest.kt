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
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import app.privatediary.ui.FakeEntryStore
import app.privatediary.data.photo.PhotoImage
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.NoPhotoLoader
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

    private val photos = FakePhotoActions()

    private fun vm(id: String) = EntryViewModel(id, entries, tags, photos, io = Dispatchers.Unconfined)

    @Test
    fun atTheLargestFontEveryActionStaysReachable() {
        val vm = vm(entry().id)
        compose.setContent { Themed(fontScale = 2f) { EntryScreen(vm, NoPhotoLoader, EntryNav({}, {}, {})) } }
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
        restoration.setContent { Themed { EntryScreen(vm, NoPhotoLoader, EntryNav({}, { left = true }, {})) } }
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
        compose.setContent { Themed { EntryScreen(vm, NoPhotoLoader, EntryNav({}, {}, {})) } }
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

    @Test
    fun `an entry with many photos loads only those on screen`() {
        val e = runBlocking { entries.create(title = "t", body = "b") }
        photos.fill(e.id, 90)
        val vm = vm(e.id)
        val asked = mutableSetOf<String>()
        val loader = PhotoLoader { id, _ -> PhotoImage.Gone.also { asked += id } }
        compose.setContent { Themed { EntryScreen(vm, loader, EntryNav({}, {}, {})) } }
        compose.awaitIdleUntil { vm.photos.size == 90 && asked.isNotEmpty() }
        assertTrue(asked.size < 45, "${asked.size} of 90 photos loaded at once")
        compose.onNodeWithTag(UiTags.VIEW_PHOTO_PREFIX + 89).performScrollTo()
        compose.awaitIdleUntil { photos.photos.last().id in asked }
    }

    @Test
    fun `the photos show in a grid and a tap opens the viewer at that photo`() {
        val e = entry()
        photos.fill(e.id, 4)
        val vm = vm(e.id)
        val tapped = mutableListOf<Int>()
        compose.setContent { Themed { EntryScreen(vm, NoPhotoLoader, EntryNav({}, {}, { tapped += it })) } }
        // The Markdown above the photos is parsed off the composition and pushes them down when it arrives: a tap
        // before that missed the photo on a slower CI machine.
        val done = compose.activity.getString(R.string.markdown_task_done)
        compose.awaitIdleUntil(timeoutMs = 10_000) {
            vm.photos.size == 4 && compose.onAllNodesWithContentDescription(done).fetchSemanticsNodes().isNotEmpty()
        }
        for (i in 0..3) compose.onNodeWithTag(UiTags.VIEW_PHOTO_PREFIX + i).assertExists()
        compose.onNodeWithTag(UiTags.VIEW_PHOTO_PREFIX + 2).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(2), tapped) }
    }
}
