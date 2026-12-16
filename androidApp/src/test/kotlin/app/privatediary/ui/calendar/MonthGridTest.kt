package app.privatediary.ui.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SPEC 4.6: whole weeks, starting on the chosen day. */
class MonthGridTest {
    @Test
    fun `every month fills whole weeks with each day in the column of its weekday`() {
        for (firstDay in listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)) {
            for (i in 0L until 36L) {
                val month = YearMonth.of(2026, 1).plusMonths(i)
                val cells = monthCells(month, firstDay)
                assertEquals(0, cells.size % 7)
                assertEquals((1..month.lengthOfMonth()).map(month::atDay), cells.filterNotNull())
                cells.forEachIndexed { at, day ->
                    if (day != null) assertEquals(firstDay.plus((at % 7).toLong()), day.dayOfWeek, "$day")
                }
                assertTrue(cells.take(7).any { it != null } && cells.takeLast(7).any { it != null }, "an empty week")
            }
        }
    }

    @Test
    fun `December 2026 starts on a Tuesday`() {
        val cells = monthCells(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertEquals(listOf(null, LocalDate.of(2026, 12, 1)), cells.take(2))
    }
}
