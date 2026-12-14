package app.privatediary.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Dates as the screens show them, in the app's language (docs/design/android-ui.md section 4): never ISO. The
 * patterns come from the string resources so each language writes dates its own way. Pure, so it is tested on the JVM.
 */
class DateLabels(
    private val locale: Locale,
    longPattern: String,
    shortPattern: String,
    numericPattern: String,
    monthPattern: String,
    private val shortFormat: String,
    private val weekdaysShort: List<String>,
) {
    private val long = DateTimeFormatter.ofPattern(longPattern, locale)
    private val short = DateTimeFormatter.ofPattern(shortPattern, locale)
    private val numeric = DateTimeFormatter.ofPattern(numericPattern, locale)
    private val month = DateTimeFormatter.ofPattern(monthPattern, locale)

    /** "Chủ Nhật, 14 tháng 12, 2026" / "Sunday, December 14, 2026". */
    fun long(date: LocalDate): String = date.format(long).replaceFirstChar { it.titlecase(locale) }

    /** "CN, 14/12" / "Sun, Dec 14". */
    fun short(date: LocalDate): String = shortFormat.format(locale, weekdayShort(date), date.format(short))

    /** "14/12/2026" / "Dec 14, 2026": summaries and ranges. */
    fun numeric(date: LocalDate): String = date.format(numeric)

    /** "THÁNG 12, 2026" / "DECEMBER 2026": the group label of the timeline. */
    fun month(date: LocalDate): String = date.format(month).uppercase(locale)

    /** "CN" / "Sun": under the day number of a card. */
    fun weekdayShort(date: LocalDate): String = weekdaysShort[date.dayOfWeek.value - 1]

    companion object {
        /** The entry date (`YYYY-MM-DD`, SPEC 3.2), or null for a damaged value. */
        fun parse(entryDate: String): LocalDate? = try {
            LocalDate.parse(entryDate)
        } catch (expected: DateTimeParseException) {
            null
        }
    }
}

/** [DateLabels] for the language in use; recreated when the language changes. */
@Composable
fun rememberDateLabels(): DateLabels {
    val locale = LocalConfiguration.current.locales[0]
    val long = stringResource(R.string.date_long)
    val short = stringResource(R.string.date_short_pattern)
    val numeric = stringResource(R.string.date_numeric)
    val month = stringResource(R.string.date_month_group)
    val shortFormat = stringResource(R.string.date_short)
    val weekdays = stringArrayResource(R.array.weekdays_short)
    return remember(locale, long, short, numeric, month, shortFormat) {
        DateLabels(locale, long, short, numeric, month, shortFormat, weekdays.toList())
    }
}
