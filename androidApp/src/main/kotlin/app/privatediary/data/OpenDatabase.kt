package app.privatediary.data

import android.database.sqlite.SQLiteException
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.Job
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
    }
}
