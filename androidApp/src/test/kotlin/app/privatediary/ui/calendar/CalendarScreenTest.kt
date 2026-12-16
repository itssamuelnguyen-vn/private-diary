package app.privatediary.ui.calendar

import android.database.sqlite.SQLiteException
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.FakeInsightsStore
import app.privatediary.ui.FakeInsightsStore.Companion.entry
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.isOnScreen
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SPEC 4.6: marked days, the sheet of a day, "write for this day", moving between months. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "+vi")
class CalendarScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 16)
    private val store = FakeInsightsStore()
    private val vm = CalendarViewModel(store, { today }, Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()

    private fun show(fontScale: Float = 1f) = compose.setContent {
        val nav = CalendarNav({ calls += "open:$it" }, { calls += "write:$it" })
        Themed(fontScale) { CalendarScreen(vm, NoPhotoLoader, nav) }
    }

    private fun day(date: String) = compose.onNodeWithTag(UiTags.CALENDAR_DAY_PREFIX + date)

    @Test
    fun aDaySaysItsDateItsEntriesAndItsMood() {
        val first = LocalDate.of(2026, 12, 1)
        store.byDay[first] = listOf(entry("a", "2026-12-01", "A", mood = 4), entry("b", "2026-12-01", "B"))
        show()
        day("2026-12-01").assertContentDescriptionEquals("Thứ Ba, 1 tháng 12, 2026, 2 bài, Vui")
        day("2026-12-02").assertContentDescriptionEquals("Thứ Tư, 2 tháng 12, 2026")
    }

    @Test
    fun aDayOpensItsEntriesAndOffersToWrite() {
        store.byDay[today] = listOf(entry("a", "2026-12-16", "Họp"))
        show()
        day("2026-12-16").performClick()
        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + "a").performClick()
        compose.onNodeWithTag(UiTags.CALENDAR_WRITE).performClick()
        compose.runOnIdle { assertEquals(listOf("open:a", "write:2026-12-16"), calls) }
    }

    @Test
    fun aDayWithoutEntriesSaysSo() {
        show()
        day("2026-12-02").performClick()
        compose.onNodeWithText("Chưa có bài nào cho ngày này.").assertIsDisplayed()
        compose.runOnIdle { vm.closeDay() }
        compose.onNodeWithTag(UiTags.CALENDAR_SHEET).assertDoesNotExist()
    }

    @Test
    fun theMonthsMoveAndTodayComesBack() {
        show()
        compose.onNodeWithTag(UiTags.CALENDAR_TODAY).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.CALENDAR_NEXT).performClick()
        compose.onNodeWithTag(UiTags.CALENDAR_MONTH).assertTextEquals("THÁNG 1, 2027")
        compose.onNodeWithTag(UiTags.CALENDAR_PREVIOUS).performClick()
        compose.onNodeWithTag(UiTags.CALENDAR_PREVIOUS).performClick()
        compose.onNodeWithTag(UiTags.CALENDAR_MONTH).assertTextEquals("THÁNG 11, 2026")
        compose.onNodeWithTag(UiTags.CALENDAR_TODAY).performClick()
        compose.onNodeWithTag(UiTags.CALENDAR_MONTH).assertTextEquals("THÁNG 12, 2026")
        assertTrue(YearMonth.of(2027, 1) in store.months)
    }

    @Test
    fun comingBackShowsWhatChanged() {
        show()
        compose.runOnIdle { vm.open(today) }
        assertEquals(emptyList(), vm.dayEntries)
        store.byDay[today] = listOf(entry("a", "2026-12-16", "Mới"))
        compose.runOnIdle { vm.refresh() }
        compose.awaitIdleUntil { vm.dayEntries?.size == 1 && vm.marks[today]?.entries == 1 }
    }

    @Test
    fun anErrorIsSaidAndALockIsNot() {
        store.error = SQLiteException("test")
        show()
        compose.onNodeWithTag(UiTags.INSIGHTS_ERROR).assertIsDisplayed()
        store.error = SessionLockedException()
        compose.runOnIdle { vm.refresh() }
        compose.onNodeWithTag(UiTags.INSIGHTS_ERROR).assertDoesNotExist()
        assertNull(vm.day)
    }

    @Test
    fun atTheLargestFontTheMonthCanStillBeChanged() {
        show(fontScale = 2f)
        for (tag in listOf(UiTags.CALENDAR_PREVIOUS, UiTags.CALENDAR_NEXT, UiTags.CALENDAR_MONTH)) {
            assertTrue(compose.isOnScreen(tag), "$tag off screen")
        }
    }
}
