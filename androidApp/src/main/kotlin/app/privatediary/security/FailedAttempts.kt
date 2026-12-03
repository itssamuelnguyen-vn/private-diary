package app.privatediary.security

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.flow.first

/**
 * Persisted failure counter (SPEC 4.2). [anchorElapsedMs] / [anchorBootCount] mark the last counted attempt on the
 * monotonic clock; the lockout window starts there. Holds no secret.
 */
data class AttemptRecord(val failures: Int, val anchorElapsedMs: Long, val anchorBootCount: Int?) {
    companion object {
        val NONE = AttemptRecord(failures = 0, anchorElapsedMs = 0, anchorBootCount = null)
    }
}

interface AttemptStore {
    suspend fun load(): AttemptRecord

    /** Returns only once the record is durably on disk. */
    suspend fun save(record: AttemptRecord)

    /** Atomic read-modify-write; returns once the result is durably on disk. */
    suspend fun update(transform: (AttemptRecord) -> AttemptRecord): AttemptRecord
}

/** SPEC 4.2: 5 failures → 30 s, then doubling for every further failure, at most 1 hour. */
object LockoutPolicy {
    const val FAILURES_BEFORE_LOCKOUT = 5
    const val FIRST_LOCKOUT_MS = 30_000L
    const val MAX_LOCKOUT_MS = 3_600_000L
    private const val MAX_SHIFT = 7 // 30 s * 2^7 > 1 h

    fun lockoutMs(failures: Int): Long {
        if (failures < FAILURES_BEFORE_LOCKOUT) return 0
        val shift = failures - FAILURES_BEFORE_LOCKOUT
        return if (shift >= MAX_SHIFT) MAX_LOCKOUT_MS else minOf(MAX_LOCKOUT_MS, FIRST_LOCKOUT_MS shl shift)
    }
}

/**
 * Password attempt limiting (SPEC 4.2, your requirement 2).
 *
 * [beforeAttempt] counts the attempt as a failure and saves it BEFORE the caller runs Argon2id; only [onSuccess]
 * resets the count. Killing the app during the KDF therefore still costs an attempt. Time is measured with
 * `elapsedRealtime`; after a reboot (other BOOT_COUNT, or the clock behind the anchor) the full lockout restarts.
 *
 * Every read-decide-write happens inside one [AttemptStore.update] transaction (review finding 8): two lock
 * screens that try at the same moment are both counted, and neither can slip past a lockout.
 */
class FailedAttempts(private val store: AttemptStore, private val clock: MonotonicClock) {

    sealed interface Gate {
        data object Proceed : Gate

        data class LockedOut(val remainingMs: Long) : Gate
    }

    suspend fun failures(): Int = store.load().failures

    suspend fun remainingLockoutMs(): Long {
        var remaining = 0L
        store.update { record ->
            val (next, left) = withReanchoredLockout(record)
            remaining = left
            next
        }
        return remaining
    }

    suspend fun beforeAttempt(): Gate {
        var gate: Gate = Gate.Proceed
        store.update { record ->
            val (anchored, left) = withReanchoredLockout(record)
            if (left > 0) {
                gate = Gate.LockedOut(left)
                anchored
            } else {
                gate = Gate.Proceed
                val failures = if (record.failures == Int.MAX_VALUE) record.failures else record.failures + 1
                AttemptRecord(failures, clock.elapsedRealtimeMs(), clock.bootCount())
            }
        }
        return gate
    }

    suspend fun onSuccess() {
        store.update { AttemptRecord.NONE }
    }

    /**
     * The remaining lockout for [record]. After a reboot the old anchor means nothing on the new clock: the record
     * comes back with a fresh anchor, so the full lockout restarts from now.
     */
    private fun withReanchoredLockout(record: AttemptRecord): Pair<AttemptRecord, Long> {
        val lockout = LockoutPolicy.lockoutMs(record.failures)
        if (lockout == 0L) return record to 0L
        val now = clock.elapsedRealtimeMs()
        val boot = clock.bootCount()
        val rebooted = boot != record.anchorBootCount || now < record.anchorElapsedMs
        return if (rebooted) {
            record.copy(anchorElapsedMs = now, anchorBootCount = boot) to lockout
        } else {
            record to (record.anchorElapsedMs + lockout - now).coerceAtLeast(0)
        }
    }
}

/** DataStore-backed [AttemptStore]: `edit`/`updateData` return after the new file is written and synced (SPEC 4.2). */
class DataStoreAttemptStore(private val dataStore: DataStore<Preferences>) : AttemptStore {

    override suspend fun load(): AttemptRecord = recordOf(dataStore.data.first())

    override suspend fun save(record: AttemptRecord) {
        dataStore.edit { prefs -> write(prefs, record) }
    }

    override suspend fun update(transform: (AttemptRecord) -> AttemptRecord): AttemptRecord {
        var result = AttemptRecord.NONE
        dataStore.updateData { prefs ->
            val current = recordOf(prefs)
            val next = transform(current)
            result = next
            if (next == current) prefs else prefs.toMutablePreferences().also { write(it, next) }
        }
        return result
    }

    companion object {
        private val FAILURES = intPreferencesKey("failures")
        private val ANCHOR_ELAPSED = longPreferencesKey("anchor_elapsed_ms")
        private val ANCHOR_BOOT = intPreferencesKey("anchor_boot_count")

        fun recordOf(prefs: Preferences) = AttemptRecord(
            failures = prefs[FAILURES] ?: 0,
            anchorElapsedMs = prefs[ANCHOR_ELAPSED] ?: 0,
            anchorBootCount = prefs[ANCHOR_BOOT],
        )

        private fun write(prefs: MutablePreferences, record: AttemptRecord) {
            prefs[FAILURES] = record.failures
            prefs[ANCHOR_ELAPSED] = record.anchorElapsedMs
            val boot = record.anchorBootCount
            if (boot == null) prefs.remove(ANCHOR_BOOT) else prefs[ANCHOR_BOOT] = boot
        }

        /**
         * What an unreadable attempt file is replaced with (review finding 9): fail CLOSED, as if the 5th wrong
         * password had just been typed. The anchor lies in the future, which [FailedAttempts] treats like a reboot
         * (also on devices without BOOT_COUNT): the full first lockout starts from the next read. Never 0 failures,
         * or corrupting the file would reset the counter.
         */
        fun corruptionReplacement(): Preferences = mutablePreferencesOf().also {
            write(it, AttemptRecord(LockoutPolicy.FAILURES_BEFORE_LOCKOUT, Long.MAX_VALUE, anchorBootCount = null))
        }

        /** For `preferencesDataStore(corruptionHandler = ...)`. */
        fun corruptionHandler() = ReplaceFileCorruptionHandler { corruptionReplacement() }
    }
}
