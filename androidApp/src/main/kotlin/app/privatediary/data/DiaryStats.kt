package app.privatediary.data

import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.MoodRow
import app.privatediary.data.db.TagEntity
import app.privatediary.data.db.TagUse
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters

/** An entry with its tags, as a card shows it. */
data class TaggedEntry(val entry: EntrySummary, val tags: List<TagEntity>) {
    override fun toString() = "TaggedEntry(${entry.id})"
}

/** A day of the calendar with [entries] entries; [mood] is their average, rounded, or null when none has one. */
data class DayMark(val entries: Int, val mood: Int?)

/** SPEC 4.9. */
data class DiaryStats(val entries: Int, val words: Long, val streaks: Streaks, val topTags: List<TagUse>)

/** Days in a row with an entry: the run that is still going, and the longest ever. */
data class Streaks(val current: Int, val longest: Int)

/**
 * The streaks of [days] (distinct, oldest first) as of [today]. The day an entry is about counts, not when it was
 * typed. A day not written yet does not break the run: it is still going when it reaches yesterday. Days after [today]
 * are ignored.
 */
fun streaks(days: List<LocalDate>, today: LocalDate): Streaks {
    var run = 0
    var longest = 0
    var last: LocalDate? = null
    for (day in days) {
        if (day > today) break
        run = if (last?.plusDays(1) == day) run + 1 else 1
        longest = maxOf(longest, run)
        last = day
    }
    val goingOn = last != null && last >= today.minusDays(1)
    return Streaks(if (goingOn) run else 0, longest)
}

/** What one column of the mood chart covers. */
enum class MoodPeriod {
    WEEK {
        override fun startOf(day: LocalDate, weekStart: DayOfWeek): LocalDate =
            day.with(TemporalAdjusters.previousOrSame(weekStart))

        override fun back(start: LocalDate, periods: Long): LocalDate = start.minusWeeks(periods)
    },
    MONTH {
        override fun startOf(day: LocalDate, weekStart: DayOfWeek): LocalDate = day.withDayOfMonth(1)

        override fun back(start: LocalDate, periods: Long): LocalDate = start.minusMonths(periods)
    }, ;

    /** The first day of the period that holds [day]; a week begins on [weekStart] (SPEC 4.15). */
    abstract fun startOf(day: LocalDate, weekStart: DayOfWeek): LocalDate

    /** The start of the period [periods] before the one that begins on [start]. */
    protected abstract fun back(start: LocalDate, periods: Long): LocalDate

    /** The first days of the last [MOOD_COLUMNS] periods up to [today], oldest first. */
    fun starts(today: LocalDate, weekStart: DayOfWeek): List<LocalDate> =
        (MOOD_COLUMNS - 1 downTo 0).map { back(startOf(today, weekStart), it.toLong()) }
}

/** The chart shows the last 12 weeks or months (SPEC 4.9). */
const val MOOD_COLUMNS = 12

/** A column of the mood chart: the average of every entry with a mood in the period, or null when there is none. */
data class MoodPoint(val start: LocalDate, val average: Double?)

fun moodSeries(
    rows: List<MoodRow>,
    today: LocalDate,
    period: MoodPeriod,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
): List<MoodPoint> {
    val byStart = rows.groupBy { row -> parseDay(row.date)?.let { period.startOf(it, weekStart) } }
    return period.starts(today, weekStart).map { start ->
        val inPeriod = byStart[start].orEmpty()
        val count = inPeriod.sumOf { it.count }
        MoodPoint(start, if (count == 0) null else inPeriod.sumOf { it.total }.toDouble() / count)
    }
}

/** The "MM-DD" of earlier years to show on [today] (SPEC 4.8): February 29 shows on the 28th of a year without one. */
fun onThisDayKeys(today: LocalDate): List<String> {
    val key = today.toString().takeLast(MONTH_DAY_LENGTH)
    return if (key == FEBRUARY_28 && !today.isLeapYear) listOf(key, FEBRUARY_29) else listOf(key)
}

/** An `entry_date`, or null for a damaged value. */
internal fun parseDay(date: String): LocalDate? = try {
    LocalDate.parse(date)
} catch (expected: DateTimeParseException) {
    null
}

private const val MONTH_DAY_LENGTH = 5
private const val FEBRUARY_28 = "02-28"
private const val FEBRUARY_29 = "02-29"
