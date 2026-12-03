package app.privatediary.ui.trash

import app.privatediary.data.TrashPolicy

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Days left before a trashed entry is deleted for good (SPEC 4.11), rounded up, never negative. */
fun daysLeft(deletedAt: Long, nowMs: Long): Long {
    val remaining = deletedAt + TrashPolicy.RETENTION_DAYS * DAY_MS - nowMs
    return if (remaining <= 0) 0 else (remaining + DAY_MS - 1) / DAY_MS
}
