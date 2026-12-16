package app.privatediary.data

import app.privatediary.data.db.MoodRow
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** SPEC 4.8, 4.9: streaks, the periods of the mood chart, February 29. */
class DiaryStatsTest {
    private val today = LocalDate.of(2026, 12, 16) // a Wednesday

    private fun ago(vararg days: Long) = days.sortedDescending().map { today.minusDays(it) }

    @Test
    fun `no entry means no streak`() {
        assertEquals(Streaks(0, 0), streaks(emptyList(), today))
    }

    @Test
    fun `a streak that includes today is going on`() {
        assertEquals(Streaks(3, 3), streaks(ago(0, 1, 2), today))
    }

    @Test
    fun `a streak up to yesterday is still going on and one before that is over`() {
        assertEquals(Streaks(2, 2), streaks(ago(1, 2), today))
        assertEquals(Streaks(0, 2), streaks(ago(2, 3), today))
    }

    @Test
    fun `a missed day starts again and the longest streak is kept`() {
        assertEquals(Streaks(1, 4), streaks(ago(0, 2, 3, 4, 5), today))
    }

    @Test
    fun `days after today do not count`() {
        val days = listOf(today, today.plusDays(1), today.plusDays(2))
        assertEquals(Streaks(1, 1), streaks(days, today))
    }

    @Test
    fun `a streak goes on across the end of a month and of a year`() {
        val newYear = LocalDate.of(2027, 1, 1)
        assertEquals(Streaks(3, 3), streaks(listOf(newYear.minusDays(2), newYear.minusDays(1), newYear), newYear))
    }

    @Test
    fun `the last twelve weeks start on Mondays and the last twelve months on the first`() {
        val weeks = MoodPeriod.WEEK.starts(today, DayOfWeek.MONDAY)
        assertEquals(12, weeks.size)
        assertEquals(LocalDate.of(2026, 12, 14), weeks.last())
        assertEquals(LocalDate.of(2026, 9, 28), weeks.first())
        val months = MoodPeriod.MONTH.starts(today, DayOfWeek.MONDAY)
        assertEquals(LocalDate.of(2026, 1, 1), months.first())
        assertEquals(LocalDate.of(2026, 12, 1), months.last())
    }

    @Test
    fun `weeks start on the chosen day, and an entry counts in the week that holds it`() {
        assertEquals(LocalDate.of(2026, 12, 13), MoodPeriod.WEEK.starts(today, DayOfWeek.SUNDAY).last())
        assertEquals(LocalDate.of(2026, 12, 12), MoodPeriod.WEEK.starts(today, DayOfWeek.SATURDAY).last())
        val sunday = listOf(MoodRow("2026-12-13", 5, 1))
        assertEquals(5.0, moodSeries(sunday, today, MoodPeriod.WEEK, DayOfWeek.SUNDAY).last().average)
        assertNull(moodSeries(sunday, today, MoodPeriod.WEEK, DayOfWeek.MONDAY).last().average)
    }

    @Test
    fun `an average weighs every entry the same, not every day`() {
        // Monday: one entry at 5; Tuesday: three entries at 1.
        val rows = listOf(MoodRow("2026-12-14", 5, 1), MoodRow("2026-12-15", 3, 3))
        val points = moodSeries(rows, today, MoodPeriod.WEEK)
        assertEquals(2.0, points.last().average)
        assertNull(points.first().average, "a week without a mood has no value, not a zero")
    }

    @Test
    fun `February 29 shows on the 28th only in years without one`() {
        assertEquals(listOf("02-28", "02-29"), onThisDayKeys(LocalDate.of(2027, 2, 28)))
        assertEquals(listOf("02-28"), onThisDayKeys(LocalDate.of(2028, 2, 28)))
        assertEquals(listOf("02-29"), onThisDayKeys(LocalDate.of(2028, 2, 29)))
        assertEquals(listOf("12-16"), onThisDayKeys(today))
    }
}
