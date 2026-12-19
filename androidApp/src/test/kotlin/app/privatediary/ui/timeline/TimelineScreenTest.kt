package app.privatediary.ui.timeline

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsSelected
import app.privatediary.data.TaggedEntry
import app.privatediary.data.TimelineFilter
import app.privatediary.data.photo.PhotoImage
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.FakeInsightsStore
import app.privatediary.ui.Themed
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.UiTags
import app.privatediary.ui.hasTagPrefix
import app.privatediary.ui.isOnScreen
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * SPEC 4.3, docs/design/android-ui.md section 5.3: top bar (Settings, ⋮ tags and trash), month headers, cards
 * (title or first line, moon, favourite, tags, "from laptop"), filter chips, FAB, empty state. The paged data itself
 * is tested in [TimelineViewModelTest]; paging-compose's presenter is not reliable under Robolectric, so the list is
 * passed directly here (the real screen passes its LazyPagingItems).
 */
@RunWith(AndroidJUnit4::class)
class TimelineScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val work = TagEntity("t1", "Công việc")

    private fun e(id: String, date: String, title: String, origin: String = "android", mood: Int? = 4) =
        EntrySummary(id, date, 0, title, "## dòng đầu **đậm**\ndòng hai", mood, id == "b", 3, origin)

    private val items = listOf(
        TimelineItem.Month(MonthKey(2026, 12)),
        TimelineItem.Card(e("a", "2026-12-13", "Tháng 12 a"), listOf(work)),
        TimelineItem.Card(e("b", "2026-12-01", ""), emptyList()),
        TimelineItem.Month(MonthKey(2026, 11)),
        TimelineItem.Card(e("c", "2026-11-20", "Từ máy tính", origin = "desktop"), emptyList()),
    )

    private val opened = mutableListOf<String>()
    private var loader: PhotoLoader = NoPhotoLoader
    private var shownFilter = TimelineFilter()
    private var earlier: List<TaggedEntry> = emptyList()

    private fun nav() = TimelineNav(
        onOpen = { opened += "open:$it" },
        onNew = { opened += "new" },
        onTags = { opened += "tags" },
        onTrash = { opened += "trash" },
    )

    private fun count(prefix: String) = compose.onAllNodes(hasTagPrefix(prefix)).fetchSemanticsNodes().size

    private fun show(list: List<TimelineItem>, fontScale: Float = 1f, initial: TimelineFilter = TimelineFilter()) {
        var filter by mutableStateOf(initial)
        compose.setContent {
            shownFilter = filter
            Themed(fontScale) {
                TimelineContent(
                    filter = filter,
                    tags = listOf(work),
                    count = list.size,
                    loaded = true,
                    itemAt = { list[it] },
                    onFavorites = { filter = filter.copy(favoritesOnly = !filter.favoritesOnly) },
                    onTag = { filter = filter.copy(tagId = it) },
                    nav = nav(),
                    photos = TimelinePhotos(loader, { filter = filter.copy(withPhotos = !filter.withPhotos) }),
                    onThisDay = earlier,
                )
            }
        }
    }

    /**
     * 7d-A (2026-12-18): Material keeps the FAB's label out of the accessibility tree, so the button had no name for a
     * screen reader. It names itself now, once, with the Button role.
     */
    @Test
    @Config(qualifiers = "+vi")
    fun theFabHasANameForScreenReaders() {
        show(items)
        compose.onNodeWithTag(UiTags.TIMELINE_FAB)
            .assertContentDescriptionEquals("Viết bài")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHasClickAction()
    }

    @Test
    fun headersCardsFiltersAndFab() {
        show(items)
        assertEquals(3, count(UiTags.ENTRY_CARD_PREFIX))
        assertEquals(2, count(UiTags.MONTH_HEADER_PREFIX))
        compose.onNodeWithTag(UiTags.MONTH_HEADER_PREFIX + "2026-12").assertExists()
        compose.onNodeWithTag(UiTags.FILTER_FAVORITES).performClick()
        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "c").performClick()
        compose.onNodeWithTag(UiTags.TIMELINE_FAB).performClick()
        compose.runOnIdle { assertEquals(listOf("open:c", "new"), opened) }
    }

    @Test
    @Config(qualifiers = "+vi")
    fun onThisDayComesFirstAndOpensItsEntries() {
        earlier = (2022..2025).reversed().map { FakeInsightsStore.entry("y$it", "$it-12-13", "Năm $it") }
        show(items)
        compose.onNodeWithText("Ngày này năm xưa").assertIsDisplayed()
        compose.onNodeWithText("13/12/2025").assertIsDisplayed()
        assertEquals(3, count(UiTags.ON_THIS_DAY_PREFIX))
        compose.onNodeWithText("Xem thêm 1 bài").performClick()
        compose.onNodeWithTag(UiTags.ON_THIS_DAY_PREFIX + "y2022").performClick()
        compose.runOnIdle { assertEquals(listOf("open:y2022"), opened) }
    }

    @Test
    fun aFilterHidesOnThisDay() {
        earlier = listOf(FakeInsightsStore.entry("y", "2025-12-13", "Năm ngoái"))
        show(items, initial = TimelineFilter(favoritesOnly = true))
        assertEquals(0, count(UiTags.ON_THIS_DAY))
    }

    @Test
    fun theMenuLeadsToTagsAndTrash() {
        show(items)
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        compose.onNodeWithTag(UiTags.TIMELINE_MENU_TAGS).performClick()
        compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
        compose.onNodeWithTag(UiTags.TIMELINE_MENU_TRASH).performClick()
        compose.runOnIdle { assertEquals(listOf("tags", "trash"), opened) }
    }

    @Test
    @Config(qualifiers = "+vi")
    fun cardsShowLocalDatesMoonsAndNoMarkdown() {
        show(items)
        compose.onNodeWithText("THÁNG 12, 2026").assertExists()
        compose.onNodeWithContentDescription("Chủ Nhật, 13 tháng 12, 2026").assertExists()
        // Every card here has mood 4: three moons, each named for TalkBack.
        val moons = compose.onAllNodesWithContentDescription("Vui", useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(3, moons.size)
        assertEquals(0, compose.onAllNodesWithText("**", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("##", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("2026-12-13", substring = true).fetchSemanticsNodes().size)
        // Untitled card: the plain excerpt stands in for the title.
        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "b").assert(hasText("dòng đầu đậm dòng hai"))
    }

    @Test
    @Config(qualifiers = "+vi")
    fun anEmptyDiaryInvitesTheFirstEntry() {
        show(emptyList())
        compose.onNodeWithTag(UiTags.EMPTY_STATE).assertIsDisplayed()
        compose.onNodeWithTag(UiTags.TIMELINE_EMPTY_NEW).performClick()
        compose.runOnIdle { assertEquals(listOf("new"), opened) }
    }

    @Test
    fun anEmptyFilterSaysSoWithoutTheFirstEntryButton() {
        show(emptyList(), initial = TimelineFilter(favoritesOnly = true))
        compose.onNodeWithTag(UiTags.EMPTY_STATE).assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasTagPrefix(UiTags.TIMELINE_EMPTY_NEW)).fetchSemanticsNodes().size)
    }

    @Test
    fun atTheLargestFontTheTopBarActionsStayOnScreen() {
        show(items, fontScale = 2f)
        assertTrue(compose.isOnScreen(UiTags.TOP_BAR_MORE), "menu off screen")
        assertTrue(compose.isOnScreen(UiTags.TIMELINE_FAB), "FAB off screen")
    }

    @Test
    fun `a card with photos shows its first photo as a thumbnail`() {
        val asked = mutableListOf<String>()
        loader = PhotoLoader { id, _ ->
            asked += id
            PhotoImage.Ready(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        }
        val withPhoto = TimelineItem.Card(e("a", "2026-12-13", "Ảnh").copy(firstPhotoId = "ph1"), emptyList())
        val without = TimelineItem.Card(e("b", "2026-12-12", "Không ảnh"), emptyList())
        show(listOf(withPhoto, without))
        compose.onNodeWithTag(UiTags.TIMELINE_THUMB_PREFIX + "a", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, count(UiTags.TIMELINE_THUMB_PREFIX + "b"))
        compose.runOnIdle { assertEquals(listOf("ph1"), asked) }
    }

    @Test
    fun `the with-photos chip switches the filter`() {
        show(items)
        compose.onNodeWithTag(UiTags.FILTER_PHOTOS).performClick()
        compose.onNodeWithTag(UiTags.FILTER_PHOTOS).assertIsSelected()
        compose.runOnIdle { assertTrue(shownFilter.withPhotos) }
    }
}
