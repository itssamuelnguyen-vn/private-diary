package app.privatediary.domain

import app.privatediary.shared.crypto.wipe
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

/*
 * Automatic backup (SPEC 7.3, phase 4b-4): configuration and the hand-off of a temporary DEK at lock time.
 * Everything here lives in settings_secure (decision K of the 4b plan) or in memory; nothing about it is in the
 * WorkManager database, which is a plain file.
 */

/** How often the automatic backup runs (SPEC 7.3): due when the last one is at least this old. */
enum class AutoBackupPeriod(val ms: Long) {
    DAILY(DAY_MS),
    WEEKLY(WEEK_MS),
}

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val WEEK_MS = 7 * DAY_MS

/** The folder the user granted (`ACTION_OPEN_DOCUMENT_TREE`, persistable), the period, and how many backups to keep. */
data class AutoBackupConfig(val treeUri: String, val period: AutoBackupPeriod, val keep: Int) {
    init {
        require(keep in KEEP_CHOICES) { "Unexpected number of backups to keep" }
    }

    /** `v1|<period>|<keep>|<tree uri>`: the URI last, so it may hold any character. */
    fun encode() = listOf("v1", period.name, keep.toString(), treeUri).joinToString("|")

    override fun toString() = "AutoBackupConfig(period=$period, keep=$keep)"

    companion object {
        /** SPEC 7.3: 7 by default. */
        const val DEFAULT_KEEP = 7
        private const val KEEP_FEW = 3
        private const val KEEP_TWO_WEEKS = 14
        private const val KEEP_MONTH = 30
        val KEEP_CHOICES = listOf(KEEP_FEW, DEFAULT_KEEP, KEEP_TWO_WEEKS, KEEP_MONTH)
        private const val PARTS = 4
        private const val KEEP_PART = 2
        private const val URI_PART = 3

        /** Null for a missing or unreadable value (the feature is then off: never a guess). */
        fun decode(value: String?): AutoBackupConfig? {
            val parts = value?.split("|", limit = PARTS)?.takeIf { it.size == PARTS && it[0] == "v1" }
            val period = parts?.let { p -> AutoBackupPeriod.entries.firstOrNull { it.name == p[1] } }
            val keep = parts?.get(KEEP_PART)?.toIntOrNull()?.takeIf { it in KEEP_CHOICES }
            val tree = parts?.get(URI_PART)?.takeIf { it.isNotEmpty() }
            return if (period != null && keep != null && tree != null) AutoBackupConfig(tree, period, keep) else null
        }
    }
}

/** settings_secure keys of the automatic backup and of "last backup" (SPEC 7.3). Never any content. */
object BackupKeys {
    const val AUTO_CONFIG = "auto_backup_config"

    /** The documents the automatic backup made, oldest first, one URI per line: rotation deletes only these. */
    const val AUTO_DOCS = "auto_backup_docs"

    /**
     * The document being written; a run that was cut short leaves it for the next run to delete. Once the document is
     * checked and has its final name, the value becomes [AUTO_PENDING_CHECKED] + its URI: the commit point, after
     * which the next run takes the document into [AUTO_DOCS] instead of deleting it.
     */
    const val AUTO_PENDING = "auto_backup_pending"

    /** Prefix of [AUTO_PENDING] for a document checked in full and renamed (review 4b-3/4b-4 #1). */
    const val AUTO_PENDING_CHECKED = "checked|"
    const val AUTO_LAST = "auto_backup_last"

    /** `<millis>|<AutoBackupError name>` of the last failed run; removed by the next successful one. */
    const val AUTO_ERROR = "auto_backup_error"

    /** Any backup, manual or automatic (the settings page and its 14-day reminder). */
    const val LAST_BACKUP = "last_backup_at"
}

/** Why an automatic backup did not happen (shown on the backup screen, no detail that could hold content). */
enum class AutoBackupError {
    /** A KEK copy is missing or stale: the app password (and maybe the recovery key) must be typed again. */
    KEYS_NEEDED,

    /** The folder cannot be used any more (permission revoked, card removed, provider gone). */
    FOLDER,

    /** Writing or checking failed. */
    FAILED,

    /**
     * The diary holds what a backup refuses (over the limits, a tag name too long, a damaged photo): only the user
     * can fix it; a manual backup names it (SPEC 7.1, 7.3).
     */
    CONTENT,

    /** The run was cut short (deadline, app killed); its unfinished file is deleted. */
    INTERRUPTED,
    ;

    companion object {
        /** The time and reason stored in [BackupKeys.AUTO_ERROR] (`<millis>|<name>`), or null if unreadable. */
        fun parse(value: String?): Pair<Long, AutoBackupError>? {
            val parts = value?.split("|", limit = 2)?.takeIf { it.size == 2 }
            val error = parts?.let { p -> entries.firstOrNull { it.name == p[1] } }
            val time = parts?.get(0)?.toLongOrNull()
            return if (error != null && time != null) time to error else null
        }
    }
}

/** The temporary DEK handed to the automatic backup and the elapsed-realtime deadline after which it is useless. */
class TempDek(val dek: ByteArray, val deadlineElapsedMs: Long) {
    override fun toString() = "TempDek(***)"
}

/** Calls [every]'s tick once per period of AWAKE time (production: a timer thread; it does not run in deep sleep). */
fun interface Ticker {
    fun every(periodMs: Long, tick: () -> Unit): AutoCloseable
}

/**
 * Runs an action once [elapsedMs] (elapsed realtime, which counts deep sleep) reaches a deadline (review 4b-3/4b-4
 * #2). A one-shot timer counts only awake time, so a phone asleep for hours would hold a key long past its deadline.
 * Here [ticker] compares the clock with the deadline every [periodMs] of awake time, and once when scheduled: the
 * action runs at most [periodMs] of awake time after the phone wakes past the deadline. Known limit: while the CPU
 * sleeps nothing runs, so the key stays in RAM until that first check after waking.
 */
class Watchdog(
    private val elapsedMs: () -> Long,
    private val ticker: Ticker,
    private val periodMs: Long = TICK_MS,
) {
    /** Runs [action] once, on the ticker's thread (or here, if [deadlineElapsedMs] has passed); close to cancel. */
    fun schedule(deadlineElapsedMs: Long, action: () -> Unit): AutoCloseable =
        Deadline(deadlineElapsedMs, action).also { it.start() }

    private inner class Deadline(private val deadline: Long, private val action: () -> Unit) : AutoCloseable {
        private val done = AtomicBoolean(false)

        @Volatile
        private var ticks: AutoCloseable? = null

        fun start() {
            val started = ticker.every(periodMs, ::check)
            ticks = started
            if (done.get()) started.close() // fired (or closed) before the ticks were stored
            check()
        }

        private fun check() {
            if (elapsedMs() >= deadline && done.compareAndSet(false, true)) {
                ticks?.close()
                action()
            }
        }

        override fun close() {
            done.set(true)
            ticks?.close()
        }
    }

    companion object {
        /** One check per second of awake time: cheap, and the bound on the delay after waking. */
        const val TICK_MS = 1_000L
    }
}

/**
 * Holds at most one copy of the DEK for the automatic backup (safety addition 1 of the 4b plan), in this process's
 * memory only, never on disk or in WorkManager's data. It is wiped when it is replaced, when [take] finds it past its
 * deadline, and by [watchdog] at the deadline if nobody took it (measured on the elapsed-realtime clock, deep sleep
 * included: at the first check after the phone wakes). [take] hands it over: the taker wipes it.
 */
class TempDekVault(
    private val elapsedMs: () -> Long,
    private val watchdog: Watchdog,
    private val lifetimeMs: Long = LIFETIME_MS,
) {
    private val guard = Any()
    private var held: TempDek? = null
    private var timer: AutoCloseable? = null

    /** Takes ownership of [dekCopy]. */
    fun put(dekCopy: ByteArray) {
        val entry = TempDek(dekCopy, elapsedMs() + lifetimeMs)
        val old = synchronized(guard) {
            val previous = held to timer
            held = entry
            timer = watchdog.schedule(entry.deadlineElapsedMs) { expire(entry) }
            previous
        }
        old.second?.close()
        old.first?.dek?.wipe()
    }

    /** The DEK and its deadline, if still within it; the caller owns (and wipes) the array. */
    fun take(): TempDek? {
        val (entry, oldTimer) = synchronized(guard) { (held to timer).also { held = null; timer = null } }
        oldTimer?.close()
        val expired = entry != null && elapsedMs() >= entry.deadlineElapsedMs
        if (expired) entry?.dek?.wipe()
        return entry.takeUnless { expired }
    }

    /** Wipes the copy, if any: no backup will use it (SPEC 4.15 "delete all data"). */
    fun drop() {
        take()?.dek?.wipe()
    }

    private fun expire(entry: TempDek) {
        val expired = synchronized(guard) { (held === entry).also { if (it) held = null } }
        if (expired) entry.dek.wipe()
    }

    companion object {
        /** The hard deadline of the 4b plan: the backup must have finished 60 s after the lock. */
        const val LIFETIME_MS = 60_000L
    }
}

/** Starts the automatic backup work (production: WorkManager, expedited where the system allows it). */
fun interface AutoBackupScheduler {
    fun schedule()
}

/**
 * At lock time (SPEC 7.3): the save step [checkDue] reads, while the database is still open, whether an automatic
 * backup is due; the hand-off step [handOff] then copies the DEK into [vault] and schedules the work, only if it is.
 * When it is not due nothing is copied.
 */
class AutoBackupTrigger(
    private val settings: SecureSettingsStore,
    private val vault: TempDekVault,
    private val scheduler: AutoBackupScheduler,
    private val now: () -> Long,
) {
    @Volatile
    private var due = false

    /** Save step of the lock: may still read the database. Throws only [CancellationException] (the step's timeout). */
    suspend fun checkDue() {
        due = false
        due = try {
            isDue(settings, now())
        } catch (e: CancellationException) {
            throw e // the save step timed out: no backup this time (review 4b-3/4b-4 #13c)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of a lock step (database closed or failing): no backup this time; the lock goes on.
            false
        }
    }

    /** Hand-off step of the lock: [dek] is wiped right after this returns, so it is copied here. */
    fun handOff(dek: ByteArray) {
        if (!due) return
        due = false
        vault.put(dek.copyOf())
        scheduler.schedule()
    }

    companion object {
        /** How long a run that needs the user (stale keys, a lost folder) waits before the DEK is handed off again. */
        const val RETRY_MS = DAY_MS

        /**
         * On, and the last automatic backup is at least one period old, or there was none, or the clock went back
         * before it (a wrong clock must not stop the backups for good). Not after a failure only the user can fix
         * (stale KEK copies, a folder that cannot be used) for [RETRY_MS] (review 4b-3/4b-4 #4): such a run would
         * take the DEK out of the session at every lock for nothing. Turning it on again clears the failure.
         */
        suspend fun isDue(settings: SecureSettingsStore, now: Long): Boolean {
            val config = AutoBackupConfig.decode(settings.get(BackupKeys.AUTO_CONFIG))
            val last = settings.get(BackupKeys.AUTO_LAST)?.toLongOrNull()
            val due = config != null && (last == null || now - last >= config.period.ms || now < last)
            return due && !waitingForUser(AutoBackupError.parse(settings.get(BackupKeys.AUTO_ERROR)), now)
        }

        private fun waitingForUser(error: Pair<Long, AutoBackupError>?, now: Long): Boolean {
            val (time, kind) = error ?: return false
            val needsUser = kind == AutoBackupError.KEYS_NEEDED || kind == AutoBackupError.FOLDER ||
                kind == AutoBackupError.CONTENT
            return needsUser && now >= time && now - time < RETRY_MS
        }
    }
}
