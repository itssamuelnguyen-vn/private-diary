package app.privatediary.ui

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import app.privatediary.data.DiaryStats
import app.privatediary.data.Streaks
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.data.db.TagUse
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.ui.calendar.CalendarNav
import app.privatediary.ui.calendar.CalendarScreen
import app.privatediary.ui.calendar.CalendarViewModel
import app.privatediary.ui.editor.EditorScreen
import app.privatediary.ui.editor.EditorViewModel
import app.privatediary.ui.entry.EntryNav
import app.privatediary.ui.entry.EntryScreen
import app.privatediary.ui.entry.EntryViewModel
import app.privatediary.ui.search.SearchScreen
import app.privatediary.ui.search.SearchViewModel
import app.privatediary.ui.stats.StatsScreen
import app.privatediary.ui.stats.StatsViewModel
import app.privatediary.ui.timeline.MonthKey
import app.privatediary.ui.timeline.TimelineContent
import app.privatediary.ui.timeline.TimelinePhotos
import app.privatediary.ui.timeline.TimelineItem
import app.privatediary.ui.timeline.TimelineNav
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/design/android-ui.md section 6: with the app in one language, no string of the other language is left on the
 * main screens (timeline, entry view, editor with its menu, search with the tabs, calendar, statistics). The strings
 * that differ between values/ and values-en/ are read from the resources themselves, so a new string is covered
 * without editing this test.
 */
@RunWith(AndroidJUnit4::class)
class LanguageSwitchTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)

    private fun stringsIn(tag: String): Map<Int, String> {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        val res = base.createConfigurationContext(config).resources
        return R.string::class.java.fields.associate { f -> f.getInt(null) to res.getString(f.getInt(null)) }
    }

    /** Strings of [other] that read differently in [shown]: none of them may be on screen. */
    private fun foreign(shown: String, other: String): Set<String> {
        val a = stringsIn(shown)
        val b = stringsIn(other)
        return b.filter { (id, text) -> a[id] != text && !text.contains('%') && text.length > 2 }.values.toSet()
    }

    private fun visibleTexts(): List<String> = compose.onAllNodes(androidx.compose.ui.test.isRoot())
        .fetchSemanticsNodes().flatMap { root -> collect(root) }

    private fun collect(node: androidx.compose.ui.semantics.SemanticsNode): List<String> {
        val own = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        return own + node.children.flatMap { collect(it) }
    }

    private fun assertNoForeign(shown: String, other: String) {
        val texts = visibleTexts()
        val foreign = foreign(shown, other)
        // Guards against a vacuous pass: the screen shows text, and the two languages do differ.
        assertTrue(texts.size > MIN_TEXTS && foreign.size > MIN_TEXTS, "texts=${texts.size}, foreign=${foreign.size}")
        // The screen does show strings of its own language (the test sees the real resources).
        assertTrue(texts.any { it in foreign(other, shown) }, "no string of '$shown' found on screen")
        val leaked = texts.filter { it in foreign }
        assertTrue(leaked.isEmpty(), "strings of '$other' shown in '$shown': $leaked")
    }

    private fun check(shown: String, other: String) {
        val e = runBlocking {
            entries.create(title = "t", body = "- [x] a", entryDate = LocalDate.of(2026, 12, 13), mood = 4)
        }
        val nav = TimelineNav({}, {}, {}, {})
        val card = TimelineItem.Card(EntrySummary(e.id, "2026-12-13", 0, "t", "b", 4, true, 1, "desktop"), emptyList())
        val list = listOf(TimelineItem.Month(MonthKey(2026, 12)), card)
        val photos = FakePhotoActions()
        val entryVm = EntryViewModel(e.id, entries, tags, photos, Dispatchers.Unconfined)
        val editorVm = EditorViewModel(
            e.id, entries, tags, AutosaveRegistry(), SavedStateHandle(), photos, io = Dispatchers.Unconfined,
            recoveredTitle = ::testRecoveredTitle,
        )
        val searchVm = SearchViewModel(entries, tags, Dispatchers.Unconfined)
        val insights = FakeInsightsStore()
        insights.stats = DiaryStats(2, 3, Streaks(1, 1), listOf(TagUse("x", "x", 1)))
        val calendarVm = CalendarViewModel(insights, { LocalDate.of(2026, 12, 13) }, Dispatchers.Unconfined)
        val statsVm = StatsViewModel(insights, { LocalDate.of(2026, 12, 13) }, Dispatchers.Unconfined)
        var step by mutableIntStateOf(0)
        compose.setContent {
            Themed {
                when (step) {
                    0 -> TimelineContent(
                        TimelineFilter(), listOf(TagEntity("x", "x")), 2, true, { list[it] }, {}, {}, nav,
                        TimelinePhotos(NoPhotoLoader, {}),
                    )
                    1 -> EntryScreen(entryVm, NoPhotoLoader, EntryNav({}, {}, {}))
                    2 -> EditorScreen(editorVm, NoPhotoLoader, onDone = {})
                    3 -> TabFrame(MainTab.SEARCH, {}) { SearchScreen(searchVm, NoPhotoLoader, {}) }
                    4 -> CalendarScreen(calendarVm, NoPhotoLoader, CalendarNav({}, {}))
                    else -> StatsScreen(statsVm)
                }
            }
        }
        for (s in 0..5) {
            compose.runOnIdle { step = s }
            compose.waitForIdle()
            if (s == 0 || s == 2) compose.onNodeWithTag(UiTags.TOP_BAR_MORE).performClick()
            compose.waitForIdle()
            assertNoForeign(shown, other)
        }
    }

    private companion object {
        const val MIN_TEXTS = 3
    }

    @Test
    @Config(qualifiers = "+en")
    fun englishShowsNoVietnamese() = check("en", "vi")

    @Test
    @Config(qualifiers = "+vi")
    fun vietnameseShowsNoEnglish() = check("vi", "en")
}
