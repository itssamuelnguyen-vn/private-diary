package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.DraftSummary
import kotlin.test.Test
import kotlin.test.assertEquals

/** The list column groups drafts by month of their entry date, newest first, damaged drafts last. */
class OutboxListOrderTest {
    private fun draft(id: String, date: String, damaged: Boolean = false) =
        DraftSummary(id, DraftState.DRAFT, damaged, date, "t", 0, 0)

    @Test
    fun `drafts are grouped by month, newest date first`() {
        val groups = groupByMonth(
            listOf(
                draft("a", "2026-11-30"),
                draft("b", "2026-12-05"),
                draft("c", "2026-12-01"),
                draft("d", "", damaged = true),
            ),
        )
        assertEquals(listOf("THÁNG 12, 2026", "THÁNG 11, 2026", ""), groups.map { it.first })
        assertEquals(listOf(listOf("b", "c"), listOf("a"), listOf("d")), groups.map { g -> g.second.map { it.itemId } })
    }
}
