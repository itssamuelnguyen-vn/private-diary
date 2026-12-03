package app.privatediary.ui.timeline

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.ui.UiTags
import app.privatediary.ui.hasTagPrefix
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.3, the screen: month headers, cards (title or first line, mood, favourite, tags, "from laptop"), filter
 * chips, FAB. The paged data itself is tested in [TimelineViewModelTest]; paging-compose's presenter is not
 * reliable under Robolectric, so the list is passed directly here (the real screen passes its LazyPagingItems).
 */
@RunWith(AndroidJUnit4::class)
class TimelineScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun e(id: String, date: String, title: String, origin: String = "android") =
        EntrySummary(id, date, 0, title, "dòng đầu\ndòng hai", 4, id == "b", 3, origin)

    private fun count(prefix: String) = compose.onAllNodes(hasTagPrefix(prefix)).fetchSemanticsNodes().size

    @Test
    fun headersCardsFiltersAndFab() {
        val work = TagEntity("t1", "Công việc")
        val items = listOf(
            TimelineItem.Month(MonthKey(2026, 12)),
            TimelineItem.Card(e("a", "2026-12-03", "Tháng 12 a"), listOf(work)),
            TimelineItem.Card(e("b", "2026-12-01", ""), emptyList()),
            TimelineItem.Month(MonthKey(2026, 11)),
            TimelineItem.Card(e("c", "2026-11-20", "Từ máy tính", origin = "desktop"), emptyList()),
        )
        var filter by mutableStateOf(TimelineFilter())
        var opened: String? = null
        var newEntry = false
        compose.setContent {
            TimelineContent(
                filter = filter,
                tags = listOf(work),
                count = items.size,
                itemAt = { items[it] },
                onFavorites = { filter = filter.copy(favoritesOnly = !filter.favoritesOnly) },
                onTag = { filter = filter.copy(tagId = it) },
                onOpen = { opened = it },
                onNew = { newEntry = true },
            )
        }
        assertEquals(3, count(UiTags.ENTRY_CARD_PREFIX))
        assertEquals(2, count(UiTags.MONTH_HEADER_PREFIX))
        compose.onNodeWithTag(UiTags.MONTH_HEADER_PREFIX + "2026-12").assertExists()
        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "b", useUnmergedTree = true).assertExists()

        compose.onNodeWithTag(UiTags.FILTER_FAVORITES).performClick()
        compose.onNodeWithTag(UiTags.FILTER_TAG_PREFIX + "Công việc").performClick()
        compose.runOnIdle { assertEquals(TimelineFilter(favoritesOnly = true, tagId = "t1"), filter) }

        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "c").performClick()
        compose.onNodeWithTag(UiTags.TIMELINE_FAB).performClick()
        compose.runOnIdle {
            assertEquals("c", opened)
            assertEquals(true, newEntry)
        }
    }
}
