package app.privatediary.ui.stats

import android.database.sqlite.SQLiteException
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.DiaryStats
import app.privatediary.data.Streaks
import app.privatediary.data.db.MoodRow
import app.privatediary.data.db.TagUse
import app.privatediary.data.moodSeries
import app.privatediary.ui.FakeInsightsStore
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.isOnScreen
import java.time.LocalDate
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SPEC 4.9: the numbers, the mood chart by week and month, the tags; an empty diary and an error. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "+vi")
class StatsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 16)
    private val store = FakeInsightsStore().apply {
        stats = DiaryStats(
            1234, 56_789, Streaks(3, 41), listOf(TagUse("t1", "nhà", 10), TagUse("t2", "việc", 2)),
        )
        series = { day, period ->
            moodSeries(listOf(MoodRow("2026-12-14", 9, 2), MoodRow("2026-11-02", 2, 1)), day, period)
        }
    }
    private val vm = StatsViewModel(store, { today }, Dispatchers.Unconfined)

    private fun show(fontScale: Float = 1f) = compose.setContent { Themed(fontScale) { StatsScreen(vm) } }

    @Test
    fun theNumbersAreWrittenAsInTheLanguage() {
        show()
        for (text in listOf("1.234", "56.789", "3 ngày", "41 ngày")) compose.onNodeWithText(text).assertExists()
    }

    @Test
    fun theChartStartsAtTheLatestWeekWithAMoodAndSaysTheChosenOne() {
        show()
        val value = compose.onNodeWithTag(UiTags.STATS_MOOD_VALUE)
        value.assertContentDescriptionEquals("Tuần 14/12/2026 – 20/12/2026: 4,5 · Rất vui")
        compose.onNodeWithTag(UiTags.STATS_MOOD_PREFIX + "2026-12-07").performScrollTo().performClick()
        value.assertContentDescriptionEquals("Tuần 7/12/2026 – 13/12/2026: không có tâm trạng")
    }

    @Test
    fun monthsShowTheirOwnAverages() {
        show()
        compose.onNodeWithTag(UiTags.STATS_PERIOD_PREFIX + "MONTH").performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.STATS_MOOD_PREFIX + "2026-11-01")
            .assertContentDescriptionEquals("Tháng 11, 2026: 2,0 · Không vui")
    }

    @Test
    fun tagsSayHowOftenTheyAreUsed() {
        show()
        compose.onNodeWithTag(UiTags.STATS_TAG_PREFIX + "nhà").assertTextContains("10 bài")
    }

    @Test
    fun anEmptyDiaryInvitesAndAnErrorIsSaid() {
        store.stats = DiaryStats(0, 0, Streaks(0, 0), emptyList())
        show()
        compose.onNodeWithTag(UiTags.EMPTY_STATE).assertIsDisplayed()
        store.error = SQLiteException("test")
        compose.runOnIdle { vm.show(java.time.DayOfWeek.MONDAY) }
        compose.onNodeWithTag(UiTags.INSIGHTS_ERROR).assertIsDisplayed()
    }

    @Test
    fun atTheLargestFontTheNumbersStayOnScreen() {
        show(fontScale = 2f)
        compose.onNodeWithText("56.789").performScrollTo().assertIsDisplayed()
        assertTrue(compose.isOnScreen(UiTags.STATS_SCREEN))
    }
}
