package app.privatediary.data

import android.content.Context
import androidx.room.Room
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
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
 *   ([SessionManager.cleanupAccess]: the autosave flush). [close] is a close step of the lock: the database is
 *   closed before the DEK is wiped.
 * - The trash is purged on every open and then hourly while open; never while closed (SPEC 3.1).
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
) : DiaryDatabaseFile {
    private val guard = Any()
    private var db: DiaryDatabase? = null
    private var passphrase: ByteArray? = null
    private var purgeJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Runs [block] on an IO thread with the open database. Throws [SessionLockedException] while locked. */
    suspend fun <T> withDb(block: suspend (DiaryDatabase) -> T): T =
        withContext(Dispatchers.IO) { block(acquire()) }

    /**
     * The open database, opening it if needed. Blocking: call only off the main thread (Paging calls its
     * PagingSource factory on IO). Throws [SessionLockedException] while locked.
     */
    fun openBlocking(): DiaryDatabase = acquire()

    fun isOpen(): Boolean = synchronized(guard) { db != null }

    override fun exists(): Boolean = context.getDatabasePath(fileName).exists()

    override fun createEmpty() {
        acquire(create = true)
    }

    override fun delete() {
        synchronized(guard) { check(db == null) { "The database is open" } }
        if (exists() && !context.deleteDatabase(fileName)) throw IOException("Database not deleted")
    }

    private fun acquire(create: Boolean = false): DiaryDatabase {
        if (session.cleanupAccess()) {
            // The lock cleanup saves into the database that is still open; it never opens one.
            return synchronized(guard) { db } ?: throw SessionLockedException()
        }
        val generation = session.lockGeneration()
        requireUnlocked(generation)
        // Lock then unlock at once: the previous cleanup must have closed the database before it reopens.
        while (!session.awaitCleanup(CLEANUP_WAIT_SLICE_MS)) requireUnlocked(generation)
        return synchronized(guard) {
            requireUnlocked(generation)
            db ?: open(create)
        }
    }

    /** No lock since [generation] was read (a database opened after a lock would stay open while locked). */
    private fun requireUnlocked(generation: Long) {
        if (session.state.value != SessionState.Unlocked || session.lockGeneration() != generation) {
            throw SessionLockedException()
        }
    }

    /** Called under [guard]. */
    private fun open(create: Boolean): DiaryDatabase {
        if (!create && !exists()) throw DatabaseMissingException()
        System.loadLibrary("sqlcipher")
        val pass = session.withDek { dek -> rawKeyLiteral(dek, deriveKey) }
        val database = Room.databaseBuilder(context, DiaryDatabase::class.java, fileName)
            .openHelperFactory(SupportOpenHelperFactory(pass, MemorySecurityHook, false))
            .addCallback(DiaryDatabase.Fts)
            .build()
        try {
            // SPEC 6.3: a wrong key fails here, not at the first real query.
            database.query("SELECT count(*) FROM sqlite_master", emptyArray()).use { it.moveToFirst() }
            // The trash purge runs before the first query of the session sees the data.
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM entries WHERE is_deleted = 1 AND deleted_at < ?",
                arrayOf(TrashPolicy.purgeCutoff(clock())),
            )
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: cleanup only
            database.close()
            pass.wipe()
            throw e
        }
        db = database
        passphrase = pass
        purgeJob = scope.launch { purgeLoop(database) }
        return database
    }

    private suspend fun purgeLoop(database: DiaryDatabase) {
        while (currentCoroutineContext().isActive) {
            delay(purgeIntervalMs)
            database.trashDao().purgeTrashedBefore(TrashPolicy.purgeCutoff(clock()))
        }
    }

    /** Close step of the lock (SPEC 6.6): close the database and wipe the SQLCipher key bytes. */
    fun close() {
        synchronized(guard) {
            purgeJob?.cancel()
            purgeJob = null
            db?.close()
            db = null
            passphrase?.wipe()
            passphrase = null
        }
    }

    /** Sets `cipher_memory_security` on every connection right after the key (SPEC 6.2). */
    private object MemorySecurityHook : SQLiteDatabaseHook {
        override fun preKey(connection: SQLiteConnection) = Unit

        override fun postKey(connection: SQLiteConnection) {
            connection.executeRaw("PRAGMA cipher_memory_security = ON", null, null)
        }
    }

    companion object {
        const val FILE_NAME = "diary.db"
        private const val PURGE_INTERVAL_MS = 60L * 60 * 1000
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
