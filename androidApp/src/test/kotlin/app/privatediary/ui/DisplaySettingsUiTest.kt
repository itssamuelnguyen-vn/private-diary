package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.DisplaySettings
import app.privatediary.data.TimelineFilter
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SecureAlertDialog
import app.privatediary.security.SecureTimePickerDialog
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
import app.privatediary.ui.theme.AppFontScale
import app.privatediary.ui.theme.LocalDisplaySettings
import app.privatediary.ui.timeline.TimelineContent
import app.privatediary.ui.timeline.TimelineItem
import app.privatediary.ui.timeline.TimelineNav
import app.privatediary.ui.timeline.TimelinePhotos
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SPEC 4.15: what the display settings change on the screens. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "+vi")
class DisplaySettingsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 16)
    private val store = FakeInsightsStore()

    private fun show(settings: DisplaySettings, phoneScale: Float = 1f, content: @Composable () -> Unit) =
        compose.setContent {
            Themed(phoneScale) {
                CompositionLocalProvider(LocalDisplaySettings provides settings) { AppFontScale(content) }
            }
        }

    @Test
    fun theTextSizeMultipliesThePhonesUpToTheLargestOfAndroid() {
        val seen = mutableMapOf<String, Float>()
        compose.setContent {
            for ((phone, own) in listOf(1f to 1.5f, 1.3f to 0.85f, 1.5f to 1.5f, 2f to 1.5f)) {
                Themed(phone) {
                    CompositionLocalProvider(LocalDisplaySettings provides DisplaySettings(fontScale = own)) {
                        AppFontScale { seen["$phone*$own"] = LocalDensity.current.fontScale }
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(mapOf("1.0*1.5" to 1.5f, "1.3*0.85" to 1.3f * 0.85f, "1.5*1.5" to 2f, "2.0*1.5" to 2f), seen)
        }
    }

    @Test
    fun aDialogHasTheSameTextSizeAsTheScreenOnce() {
        var screen = 0f
        var dialog = 0f
        compose.setContent {
            CompositionLocalProvider(LocalDisplaySettings provides DisplaySettings(fontScale = 1.5f)) {
                AppFontScale {
                    screen = LocalDensity.current.fontScale
                    SecureAlertDialog({}, {}, text = {
                        dialog = LocalDensity.current.fontScale
                        Text("x")
                    })
                }
            }
        }
        compose.runOnIdle { assertEquals(1.5f to 1.5f, screen to dialog) }
    }

    @Test
    fun theTimePickerGrowsOnlyAsFarAsItsButtonsStay() {
        val seen = mutableListOf<Float>()
        compose.setContent {
            CompositionLocalProvider(LocalDisplaySettings provides DisplaySettings(fontScale = 1.5f)) {
                SecureTimePickerDialog({}, {}, {}, {}) { seen += LocalDensity.current.fontScale }
            }
        }
        compose.runOnIdle { assertEquals(1.3f, seen.last()) }
    }

    @Test
    fun withoutMoodsTheEntryViewAndTheSearchDoNotShowThem() {
        val entries = FakeEntryStore()
        val e = runBlocking { entries.create(title = "Tên bài", body = "b", mood = 5) }
        val entryVm = EntryViewModel(e.id, entries, FakeTagStore(), FakePhotoActions(), Dispatchers.Unconfined)
        val searchVm = SearchViewModel(entries, FakeTagStore(), Dispatchers.Unconfined)
        searchVm.setMood(5)
        show(DisplaySettings(moodEnabled = false)) {
            Column {
                Box(Modifier.weight(1f)) { EntryScreen(entryVm, NoPhotoLoader, EntryNav({}, {}, {})) }
                Box(Modifier.weight(1f)) { SearchScreen(searchVm, NoPhotoLoader, onOpen = {}) }
            }
        }
        compose.awaitIdleUntil { entryVm.entry != null && searchVm.query.mood == null }
        compose.onNodeWithText("Tên bài").assertExists()
        compose.onNodeWithText("Rất vui").assertDoesNotExist()
        compose.onNodeWithTag(UiTags.SEARCH_MOOD).assertDoesNotExist()
    }

    @Test
    fun withoutMoodsTheCalendarDoesNotSayThem() {
        store.byDay[today] = listOf(FakeInsightsStore.entry("a", "2026-12-16", "A", mood = 4))
        val vm = CalendarViewModel(store, { today }, Dispatchers.Unconfined)
        show(DisplaySettings(moodEnabled = false)) { CalendarScreen(vm, NoPhotoLoader, CalendarNav({}, {})) }
        val day = compose.onNodeWithTag(UiTags.CALENDAR_DAY_PREFIX + "2026-12-16").fetchSemanticsNode()
        assertEquals(false, "Vui" in day.config.toString(), day.config.toString())
    }

    @Test
    fun theCalendarStartsOnTheChosenDay() {
        val vm = CalendarViewModel(store, { today }, Dispatchers.Unconfined)
        show(DisplaySettings(weekStart = DayOfWeek.SUNDAY)) { CalendarScreen(vm, NoPhotoLoader, CalendarNav({}, {})) }
        fun left(date: String) = compose.onNodeWithTag(UiTags.CALENDAR_DAY_PREFIX + date).fetchSemanticsNode()
            .boundsInRoot.left
        // December 6, 2026 is a Sunday: the first column, left of Monday the 7th.
        assertEquals(true, left("2026-12-06") < left("2026-12-07"))
    }

    @Test
    fun withoutMoodsTheStatisticsHaveNoMoodChartAndWeeksStartAsChosen() {
        val vm = StatsViewModel(store, { today }, Dispatchers.Unconfined)
        show(DisplaySettings(moodEnabled = false, weekStart = DayOfWeek.SATURDAY)) { StatsScreen(vm) }
        compose.onNodeWithTag(UiTags.STATS_MOOD_VALUE).assertDoesNotExist()
        compose.runOnIdle { assertEquals(setOf(DayOfWeek.SATURDAY), store.weekStarts.toSet()) }
    }

    @Test
    fun withoutMoodsTheEditorAsksForNone() {
        val vm = EditorViewModel(
            null, FakeEntryStore(), FakeTagStore(), AutosaveRegistry(), SavedStateHandle(), FakePhotoActions(),
            io = Dispatchers.Unconfined,
            recoveredTitle = ::testRecoveredTitle,
        )
        show(DisplaySettings(moodEnabled = false)) { EditorScreen(vm, NoPhotoLoader, onDone = {}) }
        compose.onNodeWithTag(UiTags.EDITOR_BODY).assertExists()
        assertEquals(0, compose.onAllNodes(hasTagPrefix(UiTags.EDITOR_MOOD_PREFIX)).fetchSemanticsNodes().size)
    }

    @Test
    fun withoutMoodsACardShowsNone() {
        val card = TimelineItem.Card(FakeInsightsStore.entry("a", "2026-12-16", "Tên bài", mood = 5).entry, emptyList())
        show(DisplaySettings(moodEnabled = false)) {
            TimelineContent(
                TimelineFilter(), emptyList(), 1, true, { card }, {}, {}, TimelineNav({}, {}, {}, {}),
                TimelinePhotos(NoPhotoLoader, {}), emptyList(),
            )
        }
        compose.onNodeWithText("Tên bài").assertExists()
        val node = compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "a").fetchSemanticsNode()
        assertEquals(false, "Rất vui" in node.config.toString(), node.config.toString())
    }
}
