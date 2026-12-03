package app.privatediary.data

/** SPEC 3.1, 4.11: a deleted entry stays in the trash for 30 days, then is deleted for good. */
object TrashPolicy {
    const val RETENTION_DAYS = 30L
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Entries moved to the trash before this time are deleted for good. */
    fun purgeCutoff(nowMs: Long): Long = nowMs - RETENTION_DAYS * DAY_MS
}
