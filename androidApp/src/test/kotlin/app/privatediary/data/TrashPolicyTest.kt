package app.privatediary.data

import kotlin.test.Test
import kotlin.test.assertEquals

/** SPEC 3.1: deleted entries stay in the trash for 30 days, then are deleted for good. */
class TrashPolicyTest {
    @Test
    fun cutoffIsThirtyDaysBeforeNow() {
        val now = 10_000_000_000L
        assertEquals(now - 30L * 24 * 60 * 60 * 1000, TrashPolicy.purgeCutoff(now))
    }
}
