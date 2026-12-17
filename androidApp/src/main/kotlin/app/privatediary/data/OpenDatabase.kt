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
        /** Expired: trashed before the cutoff, or trashed with no date at all (review #6: never listed otherwise). */
        private const val EXPIRED = "is_deleted = 1 AND (deleted_at IS NULL OR deleted_at < ?)"
        private const val PURGE_SQL = "DELETE FROM entries WHERE $EXPIRED"
        private const val FTS_OPTIMIZE_SQL = "INSERT INTO entries_fts(entries_fts) VALUES('optimize')"
        private const val FTS_SECURE_DELETE_ON = "INSERT INTO entries_fts(entries_fts, rank) VALUES('secure-delete', 1)"
        private const val FTS_SECURE_DELETE_READ = "SELECT v FROM entries_fts_config WHERE k = 'secure-delete'"
        private const val WAL_TRUNCATE_SQL = "PRAGMA wal_checkpoint(TRUNCATE)"

        /** Files of the photos of expired entries that no other row refers to (rows share no file today). */
        private const val PURGED_FILES_SQL = "SELECT DISTINCT a.file_name FROM attachments a " +
            "JOIN entries e ON e.id = a.entry_id WHERE e.$EXPIRED AND a.file_name NOT IN (" +
            "SELECT b.file_name FROM attachments b JOIN entries f ON f.id = b.entry_id " +
            "WHERE NOT (f.is_deleted = 1 AND (f.deleted_at IS NULL OR f.deleted_at < ?)))"

        /**
         * Deletes for good the entries trashed before [cutoff] (SPEC 4.11), with their tags, photo rows and FTS rows
         * (cascades and the delete trigger), then exactly their photo files: rows first, in one transaction that
         * commits, files after, so a failure in between only leaves orphan files that the open-time sweep deletes
         * (SPEC 3.4, 7.5). Never sweeps other files: it also runs hourly mid-session, where a writer may have a file
         * on disk before its row (review fix-trash-purge-and-picker #5). False when the database was busy (or any
         * other SQLite error): nothing deleted, try later; never fails the unlock.
         */
        fun purgeTrash(database: DiaryDatabase, cutoff: Long, attachmentsDir: File?): Boolean {
            val files = try {
                val sql = database.openHelper.writableDatabase
                sql.beginTransaction()
                try {
                    val names = ArrayList<String>()
                    sql.query(PURGED_FILES_SQL, arrayOf<Any?>(cutoff, cutoff)).use { c ->
                        while (c.moveToNext()) names += c.getString(0)
                    }
                    val deleted = sql.compileStatement(PURGE_SQL).use { purge ->
                        purge.bindLong(1, cutoff)
                        purge.executeUpdateDelete()
                    }
                    sql.setTransactionSuccessful()
                    names to deleted
                } finally {
                    sql.endTransaction()
                }
            } catch (expectedBusy: SQLiteException) {
                return false
            }
            if (attachmentsDir != null) files.first.forEach { AttachmentSweep.deleteOne(attachmentsDir, it) }
            if (files.second > 0) scrubAfterDelete(database)
            return true
        }

        /**
         * After entries were deleted for good (SPEC 4.11): the WAL keeps the old pages until a checkpoint; a TRUNCATE
         * checkpoint writes it back and empties it (`secure_delete` has zeroed the freed pages, FTS5's own
         * `secure-delete` removed the text from the index: [secureIndex]). Best effort and never fatal: busy, or the
         * database closed by a lock meanwhile, and the next delete or purge tries again.
         */
        fun scrubAfterDelete(database: DiaryDatabase) {
            try {
                database.openHelper.writableDatabase.query(WAL_TRUNCATE_SQL).use { it.moveToFirst() }
            } catch (expectedBusy: SQLiteException) {
                // Busy or locked: tried again after the next delete or purge.
            } catch (expectedClosed: IllegalStateException) {
                // Closed by a lock meanwhile: the last connection to close checkpoints anyway.
            }
        }

        /**
         * FTS5 `secure-delete` (SQLite 3.42+): deleting or editing an entry removes its old words from the index at
         * once, instead of leaving them in old segments until a merge (SPEC 4.11). A setting kept in the index itself;
         * when it is first turned on, one `optimize` rewrites what the index held from before. Runs when the database
         * opens; never fails the unlock.
         */
        fun secureIndex(database: DiaryDatabase) {
            try {
                val sql = database.openHelper.writableDatabase
                val on = sql.query(FTS_SECURE_DELETE_READ).use { it.moveToFirst() && it.getInt(0) == 1 }
                if (!on) {
                    sql.execSQL(FTS_SECURE_DELETE_ON)
                    sql.execSQL(FTS_OPTIMIZE_SQL)
                }
            } catch (expectedBusy: SQLiteException) {
                // Busy: turned on at the next open.
            }
        }

        /**
         * What runs when the database opens, before the session writes anything: the trash purge, then the orphan
         * sweep, but only when the purge was not busy (BACKLOG, review fix-trash-purge-and-picker #5). A busy
         * database means another connection holds the write lock, so a writer (adding photos, later sync) may have
         * a file on disk before its row; the sweep then waits for the next open instead of trusting only its grace
         * time. True when the purge ran.
         */
        fun cleanUpAtOpen(database: DiaryDatabase, cutoff: Long, attachmentsDir: File?, now: Long): Boolean {
            secureIndex(database)
            return purgeTrash(database, cutoff, attachmentsDir).also { purged ->
                if (purged && attachmentsDir != null) sweepOrphans(database, attachmentsDir, now)
            }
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
