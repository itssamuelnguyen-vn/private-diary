package app.privatediary.desktop.security

import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.shared.crypto.wipe
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SessionState { LOCKED, UNLOCKED }

/** Why the session locked (SPEC 5.2 Ctrl+L, 5.5). */
enum class LockReason { USER, IDLE, WINDOWS_SESSION_LOCKED, SLEEP, DISPLAY_OFF }

class SessionLockedException : IllegalStateException("The app is locked")

/**
 * Holds DEK_desktop and the open [OutboxStore] while the desktop app is unlocked (SPEC 5.5, 6.6).
 *
 * Lock order: [lock] switches to Locked at once, on the calling thread, and runs the lock listeners (the UI clears
 * the screen); from then on [withOutbox] refuses. Then, on [cleanupExecutor]: the save steps (autosave flush) on a
 * thread of their own, waited for at most [saveTimeoutMs]; then the outbox closes (every draft key and the device
 * secret key wiped; it waits for a store call in progress, so no write runs with wiped keys); then the DEK is wiped.
 * A save step still running after the timeout finds the outbox closed. A failing step never stops the wipe.
 *
 * Every [lock] increments a generation, even when already locked: an unlock captures [lockGeneration] before the KDF
 * and [open] refuses (and wipes what it was given) if a lock came in between, e.g. sleep while Argon2id ran.
 */
class DesktopSession(
    private val saveTimeoutMs: Long = DEFAULT_SAVE_TIMEOUT_MS,
    private val cleanupExecutor: Executor = defaultCleanupExecutor(),
) {
    private val guard = Any()
    private var dek: ByteArray? = null
    private var outbox: OutboxStore? = null
    private var generation = 0L
    private val lockListeners = CopyOnWriteArrayList<(LockReason) -> Unit>()
    private val unlockListeners = CopyOnWriteArrayList<() -> Unit>()
    private val saveSteps = CopyOnWriteArrayList<(OutboxStore) -> Unit>()
    private val mutableState = MutableStateFlow(SessionState.LOCKED)

    @Volatile
    private var lastCleanup: Future<*>? = null

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** Capture before a slow unlock step and pass to [open]. */
    fun lockGeneration(): Long = synchronized(guard) { generation }

    /**
     * Takes ownership of [newDek] and [store] (opened with that DEK). Returns false, closes [store], wipes [newDek]
     * and stays locked if [lock] was called after [sinceGeneration] was captured, or if already unlocked.
     */
    fun open(newDek: ByteArray, store: OutboxStore, sinceGeneration: Long): Boolean {
        val opened = synchronized(guard) {
            val ok = generation == sinceGeneration && dek == null
            if (ok) {
                dek = newDek
                outbox = store
                mutableState.value = SessionState.UNLOCKED
            }
            ok
        }
        if (!opened) {
            store.close()
            newDek.wipe()
            return false
        }
        unlockListeners.forEach { it() }
        return true
    }

    /** Runs [block] with the open outbox. Throws [SessionLockedException] when locked. */
    fun <T> withOutbox(block: (OutboxStore) -> T): T {
        val store = synchronized(guard) { outbox } ?: throw SessionLockedException()
        return block(store)
    }

    /**
     * Locked at once; save → close the outbox → wipe the DEK follow on the cleanup executor (class comment). The save
     * is waited for at most [saveTimeoutMs] (shorter on a sleep notice, [AutoLock]).
     */
    fun lock(reason: LockReason, saveTimeoutMs: Long = this.saveTimeoutMs) {
        // The cleanup of this lock is known to awaitCleanup from the moment the state is LOCKED, before the listeners
        // run: whoever sees LOCKED never waits on the cleanup of an earlier lock instead.
        val task = synchronized(guard) {
            generation++
            val oldDek = dek
            val oldOutbox = outbox
            dek = null
            outbox = null
            val cleanup = if (oldDek == null && oldOutbox == null) {
                null
            } else {
                FutureTask<Unit> { cleanUp(oldDek, oldOutbox, saveTimeoutMs) }
            }
            if (cleanup != null) lastCleanup = cleanup
            mutableState.value = SessionState.LOCKED
            cleanup
        }
        try {
            lockListeners.forEach { runStep { it(reason) } }
        } finally {
            // Even after an Error in a listener: the cleanup awaitCleanup now waits for must run.
            task?.let(cleanupExecutor::execute)
        }
    }

    /**
     * Waits until the cleanup of the last [lock] has finished: its save steps are done, its outbox is closed and its
     * DEK wiped, so no older outbox can still write. True when it has; false after [timeoutMs] (default: no limit).
     * An unlock waits without limit before it opens the outbox again (SPEC 6.6: "Mở khoá lại ngay … chờ việc dọn dẹp
     * lần trước xong"). Cleanups run in order on one executor, so the last one finishing means all have.
     */
    fun awaitCleanup(timeoutMs: Long = Long.MAX_VALUE): Boolean {
        val pending = lastCleanup ?: return true
        return try {
            pending.get(timeoutMs, TimeUnit.MILLISECONDS)
            true
        } catch (expected: TimeoutException) {
            false
        } catch (expected: ExecutionException) {
            // A step failed, but the cleanup has ended: its finally blocks closed the outbox and wiped the DEK.
            true
        }
    }

    /** Runs after [lock], before the outbox closes, bounded by the save timeout (SPEC 5.2: save when locking). */
    fun addSaveStep(step: (OutboxStore) -> Unit) {
        saveSteps += step
    }

    /** Runs on the thread that called [lock], right after the switch to Locked. */
    fun addLockListener(listener: (LockReason) -> Unit) {
        lockListeners += listener
    }

    /** Runs after a successful [open]. */
    fun addUnlockListener(listener: () -> Unit) {
        unlockListeners += listener
    }

    override fun toString(): String = "DesktopSession(${state.value})"

    private fun cleanUp(oldDek: ByteArray?, oldOutbox: OutboxStore?, saveTimeoutMs: Long) {
        try {
            if (oldOutbox != null) {
                try {
                    runSaveSteps(oldOutbox, saveTimeoutMs)
                } finally {
                    oldOutbox.close() // Review PR #154 N1: the draft keys go even if the save could not start.
                }
            }
        } finally {
            oldDek?.wipe()
        }
    }

    private fun runSaveSteps(store: OutboxStore, saveTimeoutMs: Long) {
        val steps = saveSteps.toList()
        if (steps.isEmpty()) return
        val saver = Thread({ steps.forEach { step -> runStep { step(store) } } }, "session-save")
        saver.isDaemon = true
        saver.start()
        try {
            saver.join(saveTimeoutMs)
        } catch (expected: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (saver.isAlive) saver.interrupt()
    }

    private companion object {
        const val DEFAULT_SAVE_TIMEOUT_MS = 2_000L

        fun defaultCleanupExecutor(): Executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "session-cleanup").apply { isDaemon = true }
        }
    }
}

/** A failing step must not stop the next one (above all, never the wipe). Nothing is logged. */
private inline fun runStep(step: () -> Unit) {
    try {
        step()
    } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
        // Boundary of a lock step: the next steps and the wipe still run; the error holds no data worth keeping.
    }
}
