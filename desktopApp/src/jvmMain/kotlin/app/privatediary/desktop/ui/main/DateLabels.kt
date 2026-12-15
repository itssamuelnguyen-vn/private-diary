package app.privatediary.desktop.ui.main

import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.Strings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Dates as the writing screen shows them (docs/design/desktop-ui.md section 5), in the app's language. */
object DateLabels {
    /** "Thứ Bảy, 5 tháng 12, 2026". */
    fun long(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(S.DATE_LONG.text, Strings.locale))
            .replaceFirstChar { it.titlecase(Strings.locale) }

    /** "CN, 6/12": the date button when the long label does not fit. */
    fun short(date: LocalDate): String = S.DATE_SHORT.format(weekdayShort(date), date.dayOfMonth, date.monthValue)

    /** "THÁNG 12, 2026" (group label of the list). */
    fun month(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(S.MONTH_GROUP.text, Strings.locale)).uppercase(Strings.locale)

    /** "T7" (under the day number). */
    fun weekdayShort(date: LocalDate): String = S.WEEKDAYS_SHORT.text.split(',')[date.dayOfWeek.value - 1].trim()

    /** The entry date of a draft (`YYYY-MM-DD`), or null for a damaged one. */
    fun parse(entryDate: String): LocalDate? = try {
        LocalDate.parse(entryDate)
    } catch (expected: DateTimeParseException) {
        null
    }
}
