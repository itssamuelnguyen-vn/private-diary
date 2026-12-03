package app.privatediary.ui.timeline

import app.privatediary.data.db.EntrySummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** SPEC 4.3: the timeline is grouped by month, newest first. */
class TimelineGroupingTest {
    private fun e(date: String) = EntrySummary("id$date", date, 0, "", "", null, false, 0)

    @Test
    fun aHeaderBeforeTheFirstEntryAndAtEveryMonthChange() {
        assertEquals(MonthKey(2026, 12), monthHeaderBetween(null, e("2026-12-03")))
        assertNull(monthHeaderBetween(e("2026-12-03"), e("2026-12-01")))
        assertEquals(MonthKey(2026, 11), monthHeaderBetween(e("2026-12-01"), e("2026-11-30")))
        assertEquals(MonthKey(2025, 12), monthHeaderBetween(e("2026-01-02"), e("2025-12-31")))
        assertNull(monthHeaderBetween(e("2026-01-02"), null))
    }
}
