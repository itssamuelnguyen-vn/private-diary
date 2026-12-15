package app.privatediary.data

import android.database.sqlite.SQLiteException
import app.privatediary.data.backup.AttachmentSweep
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.Job
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The database of one unlocked session (SPEC 6.6), its SQLCipher key bytes (wiped by [close]) and the number of
 * queries running on it, so the lock can wait for them before closing.
 */
internal class OpenDatabase(val database: DiaryDatabase, private val passphrase: ByteArray) {
    var purgeJob: Job? = null
    private val lock = ReentrantLock()
    private val idle = lock.newCondition()
    private var running = 0

    /** One more query running; pair with [release]. */
    fun enter() = lock.withLock { running++ }

    fun release() = lock.withLock {
        running--
        if (running == 0) idle.signalAll()
    }

    /** True when no query is running; false after [timeoutMs]. */
    fun awaitIdle(timeoutMs: Long): Boolean = lock.withLock {
        var leftNs = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (running > 0) {
            if (leftNs <= 0) return false
            leftNs = idle.awaitNanos(leftNs)
        }
        true
    }

    /**
     * Stops the hourly purge, waits for the running queries (at most [waitMs]), closes the database and wipes the
     * key bytes. Closing under a running transaction leaves its connection holding the write lock (Room's
     * endTransaction then tries to reopen with the wiped key) and the next unlock fails with "database is locked".
     * Bounded: past the wait the database is closed anyway, so the lock always goes on to wipe the DEK.
     */
    fun close(waitMs: Long) {
        purgeJob?.cancel()
        awaitIdle(waitMs)
        database.close()
        passphrase.wipe()
    }

    override fun toString() = "OpenDatabase(***)"

    companion object {
        private const val PURGE_SQL = "DELETE FROM entries WHERE is_deleted = 1 AND deleted_at < ?"

        /**
         * Deletes the entries trashed before [cutoff] (SPEC 3.1). A database still busy after
         * [DatabaseHolder.BUSY_TIMEOUT_MS], or any other SQLite error, never fails the unlock: false, try later.
         */
        fun purge(database: DiaryDatabase, cutoff: Long): Boolean = try {
            database.openHelper.writableDatabase.execSQL(PURGE_SQL, arrayOf(cutoff))
            true
        } catch (expectedBusy: SQLiteException) {
            false
        }

        /**
         * Deletes for good the entries trashed before [cutoff] (SPEC 4.11), with their tags, photo rows and FTS rows
         * (cascades and the delete trigger), then their photo files: rows first (the DELETE commits on its own),
         * files after, so a failure in between only leaves orphan files that a later sweep deletes (SPEC 3.4). Runs at
         * every database open and hourly while open ([DatabaseHolder]). False when the database was busy: try later.
         */
        fun purgeTrash(database: DiaryDatabase, cutoff: Long, attachmentsDir: File?, now: Long): Boolean =
            purge(database, cutoff).also { purged ->
                if (purged && attachmentsDir != null) sweepOrphans(database, attachmentsDir, now)
            }

        /**
         * Safety addition 2 of the 4b plan: image files no row refers to are deleted at open, before the session
         * writes anything ([AttachmentSweep]). Never fails the unlock: what cannot be swept now is swept at a later
         * open.
         */
        fun sweepOrphans(database: DiaryDatabase, dir: File, now: Long) {
            try {
                val referenced = HashSet<String>()
                database.query("SELECT file_name FROM attachments", emptyArray()).use { c ->
                    while (c.moveToNext()) referenced += c.getString(0)
                }
                AttachmentSweep.sweep(dir, referenced, now)
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Boundary of a best-effort cleanup (SQLite or file errors): tried again at the next open.
            }
        }
    }
}
