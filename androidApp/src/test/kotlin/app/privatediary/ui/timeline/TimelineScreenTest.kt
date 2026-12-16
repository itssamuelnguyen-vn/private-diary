package app.privatediary.ui.timeline

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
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
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.ui.Themed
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

    private fun nav() = TimelineNav(
        onOpen = { opened += "open:$it" },
        onNew = { opened += "new" },
        onSearch = { opened += "search" },
        onSettings = { opened += "settings" },
        onTags = { opened += "tags" },
        onTrash = { opened += "trash" },
    )

    private fun count(prefix: String) = compose.onAllNodes(hasTagPrefix(prefix)).fetchSemanticsNodes().size

    private fun show(list: List<TimelineItem>, fontScale: Float = 1f, initial: TimelineFilter = TimelineFilter()) {
        var filter by mutableStateOf(initial)
        compose.setContent {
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
                )
            }
        }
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
        compose.onNodeWithTag(UiTags.TIMELINE_SETTINGS).performClick()
        compose.runOnIdle { assertEquals(listOf("open:c", "new", "settings"), opened) }
    }

    @Test
    fun theSearchIconLeadsToTheSearch() {
        show(items)
        compose.onNodeWithTag(UiTags.TIMELINE_SEARCH).performClick()
        compose.runOnIdle { assertEquals(listOf("search"), opened) }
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
        assertTrue(compose.isOnScreen(UiTags.TIMELINE_SEARCH), "search icon off screen")
        assertTrue(compose.isOnScreen(UiTags.TIMELINE_SETTINGS), "settings icon off screen")
        assertTrue(compose.isOnScreen(UiTags.TOP_BAR_MORE), "menu off screen")
        assertTrue(compose.isOnScreen(UiTags.TIMELINE_FAB), "FAB off screen")
    }
}
