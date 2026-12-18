package app.privatediary.desktop.ui

import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule

/** 7d-D K6: the date picker speaks the app's language and its weeks start on Monday. */
@OptIn(ExperimentalMaterial3Api::class)
class DatePickerLanguageTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `calendar weeks start on Monday in both languages`() {
        assertEquals(DayOfWeek.MONDAY, WeekFields.of(Strings.calendarLocale).firstDayOfWeek)
        assertEquals(DayOfWeek.MONDAY, WeekFields.of(java.util.Locale.forLanguageTag("en-GB")).firstDayOfWeek)
    }

    @Test
    fun `the picker has the app's title, not Material's English one`() {
        rule.setContent {
            SecureDatePickerDialog(
                state = DatePickerState(locale = Strings.calendarLocale, initialSelectedDateMillis = 0L),
                onDismissRequest = {},
                confirmButton = { TextButton(onClick = {}) { Text(S.OK.text) } },
                dismissButton = { TextButton(onClick = {}) { Text(S.CANCEL.text) } },
            )
        }
        rule.onNodeWithText(S.PICK_DATE.text).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Select date").fetchSemanticsNodes().isEmpty())
    }
}
