package app.privatediary.ui.timeline

import app.privatediary.data.db.EntrySummary

/** A month of the timeline (SPEC 4.3). [key] is "YYYY-MM". */
data class MonthKey(val year: Int, val month: Int) {
    val key: String get() = "%04d-%02d".format(year, month)
}

private const val YEAR_END = 4
private const val MONTH_START = 5
private const val MONTH_END = 7

fun EntrySummary.month() =
    MonthKey(entryDate.substring(0, YEAR_END).toInt(), entryDate.substring(MONTH_START, MONTH_END).toInt())

/** The month header to insert between two neighbours of the newest-first list, if any. */
fun monthHeaderBetween(before: EntrySummary?, after: EntrySummary?): MonthKey? = when {
    after == null -> null
    before == null || before.month() != after.month() -> after.month()
    else -> null
}
