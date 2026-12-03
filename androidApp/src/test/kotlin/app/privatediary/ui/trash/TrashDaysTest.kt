package app.privatediary.ui.trash

import kotlin.test.Test
import kotlin.test.assertEquals

/** SPEC 4.11: each trashed entry shows the days left before it is deleted for good. */
class TrashDaysTest {
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun daysLeftRoundUpAndNeverGoBelowZero() {
        val deleted = 1_000_000_000_000L
        assertEquals(30, daysLeft(deleted, deleted))
        assertEquals(30, daysLeft(deleted, deleted + 1))
        assertEquals(29, daysLeft(deleted, deleted + day))
        assertEquals(1, daysLeft(deleted, deleted + 29 * day + 1))
        assertEquals(0, daysLeft(deleted, deleted + 31 * day))
    }
}
