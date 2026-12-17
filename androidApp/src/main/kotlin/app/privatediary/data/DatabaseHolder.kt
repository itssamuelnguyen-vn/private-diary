package app.privatediary.data

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.DiaryMigrations
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.io.IOException

/** The database file is gone while a keyfile exists (SPEC 4.1, 6.2): ask the user, never create it silently. */
class DatabaseMissingException : IllegalStateException("The diary database is missing")

/**
 * The SQLCipher database of the open session (SPEC 2.3, 6.2, 6.6).
 *
 * - Opened lazily by the first query after an unlock, on an IO thread, after the cleanup of the previous lock has
 *   finished ([SessionManager.awaitCleanup]). Key: `kdf(DEK, id 1, "pdsqlcph")`, given to SQLCipher as the raw key
 *   `x'<64 hex>'` (no PBKDF2), with `PRAGMA cipher_memory_security = ON`. The DEK is only read inside
 *   [SessionManager.withDek]; the key bytes are wiped when the database closes.
 * - While Locked every query is refused with [SessionLockedException], except from the lock cleanup itself
 *   ([SessionManager.cleanupAccess]: the autosave flush). [close] is a close step of the lock: it waits (bounded) for
 *   the queries still running, then closes the database before the DEK is wiped.
 * - At every open, image files no attachment row refers to are swept ([OpenDatabase.sweepOrphans]), before the
 *   session writes anything (4b plan, safety addition 2), unless the trash purge found the database busy
 *   ([OpenDatabase.cleanUpAtOpen]).
 * - The trash is purged on every open and then hourly while open; never while closed (SPEC 3.1). A purge that
 *   cannot run (database busy) never fails the unlock; it is tried again a minute later.
 * - A missing database file is never created implicitly (SPEC 4.1, 6.2): queries throw [DatabaseMissingException].
 *   Only [createEmpty] creates it, called by onboarding and by the user's choice on the "diary data not found"
 *   screen.
 */
class DatabaseHolder(
    private val context: Context,
    private val session: SessionManager,
    private val fileName: String = FILE_NAME,
    private val clock: () -> Long = System::currentTimeMillis,
    private val deriveKey: (ByteArray) -> ByteArray = { Kdf().derive(it, KdfContext.SQLCIPHER) },
    private val purgeIntervalMs: Long = PURGE_INTERVAL_MS,
    private val purgeRetryMs: Long = PURGE_RETRY_MS,
    private val closeWaitMs: Long = CLOSE_WAIT_MS,
    private val attachmentsDir: File? = null,
) : DiaryDatabaseFile, DatabaseAccess {
    private val guard = Any()
    private var current: OpenDatabase? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Runs [block] on an IO thread with the open database. Throws [SessionLockedException] while locked. */
    override suspend fun <T> withDb(block: suspend (DiaryDatabase) -> T): T =
        withContext(Dispatchers.IO) {
            val open = acquire()
            try {
                block(open.database)
            } finally {
                open.release()
            }
        }

    /**
     * A [PagingSource] from [create] on the open database. Blocking: call only off the main thread (Paging calls
     * its PagingSource factory on IO). Throws [SessionLockedException] while locked. Each load counts as a running
     * query, so the lock waits for it before closing; a load after the lock returns [PagingSource.LoadResult.Invalid].
     */
    fun <V : Any> pagingSource(create: (DiaryDatabase) -> PagingSource<Int, V>): PagingSource<Int, V> {
        val open = acquire()
        try {
            return LeasedPagingSource(create(open.database)) { load -> withSameDatabase(open, load) }
        } finally {
            open.release()
        }
    }

    fun isOpen(): Boolean = synchronized(guard) { current != null }

    override fun exists(): Boolean = context.getDatabasePath(fileName).exists()

    override fun createEmpty() {
        acquire(create = true).release()
    }

    override fun delete() {
        synchronized(guard) { check(current == null) { "The database is open" } }
        // Also without the main file: a deletion cut short may have left its journal files (review phase-3e-1 #15).
        context.deleteDatabase(fileName)
        val left = context.getDatabasePath(fileName).parentFile?.listFiles { f -> f.name.startsWith(fileName) }
        if (!left.isNullOrEmpty()) throw IOException("Database not deleted")
    }

    /** The open database, opened if needed, with one more running query: the caller must [OpenDatabase.release]. */
    private fun acquire(create: Boolean = false): OpenDatabase {
        if (session.cleanupAccess()) {
            // The lock cleanup saves into the database that is still open; it never opens one.
            return synchronized(guard) { current?.also { it.enter() } } ?: throw SessionLockedException()
        }
        val generation = session.lockGeneration()
        session.requireUnlockedSince(generation)
        // Lock then unlock at once: the previous cleanup must have closed the database before it reopens.
        while (!session.awaitCleanup(CLEANUP_WAIT_SLICE_MS)) session.requireUnlockedSince(generation)
        return synchronized(guard) {
            session.requireUnlockedSince(generation)
            (current ?: open(create)).also { it.enter() }
        }
    }

    /** Runs [block] as a running query of [open], or returns null if [open] is no longer the database in use. */
    private suspend fun <T> withSameDatabase(open: OpenDatabase, block: suspend () -> T): T? {
        val entered = synchronized(guard) {
            (current === open && session.state.value == SessionState.Unlocked).also { if (it) open.enter() }
        }
        if (!entered) return null
        return try {
            block()
        } finally {
            open.release()
        }
    }

    /** Called under [guard]. */
    private fun open(create: Boolean): OpenDatabase {
        if (!create && !exists()) throw DatabaseMissingException()
        System.loadLibrary("sqlcipher")
        val pass = session.withDek { dek -> rawKeyLiteral(dek, deriveKey) }
        val database = Room.databaseBuilder(context, DiaryDatabase::class.java, fileName)
            .openHelperFactory(SupportOpenHelperFactory(pass, ConnectionHook, false))
            .addCallback(DiaryDatabase.Fts)
            .addMigrations(*DiaryMigrations.ALL)
            .build()
        val purged = try {
            // SPEC 6.3: a wrong key fails here, not at the first real query.
            database.query("SELECT count(*) FROM sqlite_master", emptyArray()).use { it.moveToFirst() }
            // The trash purge runs before the first query of the session sees the data; then the full orphan sweep,
            // before the session writes anything, and only when the purge was not busy (BACKLOG, review #5).
            OpenDatabase.cleanUpAtOpen(database, TrashPolicy.purgeCutoff(clock()), attachmentsDir, clock())
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: cleanup only
            database.close()
            pass.wipe()
            throw e
        }
        val open = OpenDatabase(database, pass)
        current = open
        open.purgeJob = scope.launch { purgeLoop(open, if (purged) purgeIntervalMs else purgeRetryMs) }
        return open
    }

    private suspend fun purgeLoop(open: OpenDatabase, firstDelayMs: Long) {
        var next = firstDelayMs
        while (currentCoroutineContext().isActive) {
            delay(next)
            val cutoff = TrashPolicy.purgeCutoff(clock())
            val purged = withSameDatabase(open) {
                OpenDatabase.purgeTrash(open.database, cutoff, attachmentsDir)
            } ?: return
            next = if (purged) purgeIntervalMs else purgeRetryMs
        }
    }

    /**
     * Close step of the lock (SPEC 6.6): new queries are already refused; wait for the running ones (at most
     * [closeWaitMs], see [OpenDatabase.close]), close the database, wipe the SQLCipher key bytes.
     */
    fun close() {
        val closing = synchronized(guard) { current.also { current = null } } ?: return
        closing.close(closeWaitMs)
    }

    /**
     * On every connection right after the key: `cipher_memory_security` (SPEC 6.2), `secure_delete` so deleted
     * content is overwritten in the file (SPEC 4.11, owner's choice), and a busy timeout so a connection waits for
     * another one's write lock instead of failing at once (SPEC 6.6).
     */
    private object ConnectionHook : SQLiteDatabaseHook {
        override fun preKey(connection: SQLiteConnection) = Unit

        override fun postKey(connection: SQLiteConnection) {
            connection.executeRaw("PRAGMA cipher_memory_security = ON", null, null)
            connection.executeForLong("PRAGMA secure_delete = ON", null, null)
            connection.executeForLong("PRAGMA busy_timeout = $BUSY_TIMEOUT_MS", null, null)
        }
    }

    companion object {
        const val FILE_NAME = "diary.db"

        /** How long a connection waits for another one's write lock (`PRAGMA busy_timeout`). */
        const val BUSY_TIMEOUT_MS = 5_000L
        private const val PURGE_INTERVAL_MS = 60L * 60 * 1000
        private const val PURGE_RETRY_MS = 60L * 1000
        private const val CLOSE_WAIT_MS = 2_000L
        private const val CLEANUP_WAIT_SLICE_MS = 100L
        private const val HEX = "0123456789abcdef"

        /** `x'` and the closing `'`. */
        private const val LITERAL_OVERHEAD = 3
        private const val PREFIX_LENGTH = 2
        private const val NIBBLE = 4
        private const val LOW_NIBBLE = 0x0F

        /**
         * `x'<hex>'` as ASCII bytes, built without a String (a String cannot be wiped). The derived key is wiped
         * here; the caller wipes the returned bytes.
         */
        internal fun rawKeyLiteral(dek: ByteArray, deriveKey: (ByteArray) -> ByteArray): ByteArray {
            val key = deriveKey(dek)
            try {
                val out = ByteArray(key.size * 2 + LITERAL_OVERHEAD)
                out[0] = 'x'.code.toByte()
                out[1] = '\''.code.toByte()
                key.forEachIndexed { i, b ->
                    val at = PREFIX_LENGTH + 2 * i
                    out[at] = HEX[(b.toInt() shr NIBBLE) and LOW_NIBBLE].code.toByte()
                    out[at + 1] = HEX[b.toInt() and LOW_NIBBLE].code.toByte()
                }
                out[out.size - 1] = '\''.code.toByte()
                return out
            } finally {
                key.wipe()
            }
        }
    }
}

/** No lock since [generation] was read (a database opened after a lock would stay open while locked). */
private fun SessionManager.requireUnlockedSince(generation: Long) {
    if (state.value != SessionState.Unlocked || lockGeneration() != generation) throw SessionLockedException()
}
