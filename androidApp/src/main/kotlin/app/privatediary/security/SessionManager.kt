package app.privatediary.security

import app.privatediary.shared.crypto.wipe
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

enum class SessionState { Locked, Unlocked }

class SessionLockedException : IllegalStateException("The app is locked")

/**
 * Holds the DEK while the app is unlocked (SPEC 6.6, 2.3).
 *
 * The DEK never leaves this class except inside [withDek]; [lock] waits for a running [withDek] to finish, so the
 * array is never used after it is handed to the cleanup.
 *
 * Every [lock] increments a generation counter, even when the session is already locked (review finding 3): an
 * unlock captures [lockGeneration] before Argon2id or BiometricPrompt, and [open] refuses (and wipes the DEK) if a
 * lock happened in between, e.g. the screen was turned off while the KDF was running.
 *
 * Lock order (SPEC 6.6, phase 2a): [lock] switches to Locked at once, on the calling thread, and runs the lock
 * listeners (the UI shows the lock screen; the data layer refuses new queries). Then, on ONE dedicated cleanup
 * thread and in order: the save steps (autosave flush, suspending), bounded by [saveTimeoutMs]; the close steps
 * (close the database), always; and only then the DEK is wiped. Past the timeout the last few characters may be
 * lost, but the database is closed and the DEK wiped anyway. Between the save and the close steps, the hand-off steps
 * get the DEK being wiped ([addHandOffStep], phase 4b-4: the automatic backup copies it, under a hard deadline).
 * Code running a cleanup step may still use the
 * database ([cleanupAccess], also inside the coroutines of a save step); a new unlock waits for the previous
 * cleanup before the database reopens ([awaitCleanup]).
 */
// One class on purpose: the DEK must never leave it except through withDek and the documented hand-off step.
@Suppress("TooManyFunctions")
class SessionManager(private val saveTimeoutMs: Long = DEFAULT_SAVE_TIMEOUT_MS) {
    private val guard = Any()
    private var dek: ByteArray? = null
    private var generation = 0L
    private val listeners = mutableListOf<() -> Unit>()
    private val saveSteps = CopyOnWriteArrayList<suspend () -> Unit>()
    private val closeSteps = CopyOnWriteArrayList<() -> Unit>()
    private val handOffSteps = CopyOnWriteArrayList<(ByteArray) -> Unit>()
    private val mutableState = MutableStateFlow(SessionState.Locked)
    private val access = ThreadLocal.withInitial { false }
    private val cleanupThread: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "session-cleanup").apply { isDaemon = true }
    }

    @Volatile
    private var lastCleanup: Future<*>? = null

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** Capture this before a slow unlock step and pass it to [open]. */
    fun lockGeneration(): Long = synchronized(guard) { generation }

    /**
     * Takes ownership of [newDek]: it is wiped when the session locks. Returns false, wipes [newDek] and stays
     * locked if [lock] was called after [sinceGeneration] was captured.
     */
    fun open(newDek: ByteArray, sinceGeneration: Long): Boolean = synchronized(guard) {
        if (generation != sinceGeneration) {
            newDek.wipe()
            return false
        }
        if (dek !== newDek) dek?.wipe()
        dek = newDek
        mutableState.value = SessionState.Unlocked
        true
    }

    fun <T> withDek(block: (ByteArray) -> T): T = synchronized(guard) {
        block(dek ?: throw SessionLockedException())
    }

    /**
     * Locked at once; save → close → wipe the DEK follow on the cleanup thread (see the class comment). The cleanup of
     * this lock is known to [awaitCleanup] from the moment the state is Locked, before the listeners run: whoever
     * sees Locked never waits on the cleanup of an earlier lock instead.
     */
    fun lock() {
        val listenersDone = CountDownLatch(1)
        val toNotify = synchronized(guard) {
            generation++
            val current = dek
            dek = null
            // Queued here, under the guard: cleanups run in the order of the locks. It starts once the listeners
            // have run, even if one of them threw, so the DEK is always wiped.
            val cleanup = FutureTask {
                listenersDone.await()
                cleanUp(current)
            }
            lastCleanup = cleanup
            cleanupThread.execute(cleanup)
            mutableState.value = SessionState.Locked
            listeners.toList()
        }
        try {
            toNotify.forEach { it() }
        } finally {
            listenersDone.countDown()
        }
    }

    private fun cleanUp(oldDek: ByteArray?) {
        access.set(true)
        try {
            // Save steps are suspending (Room), so the timeout cancels them at their next suspension point, on
            // this same thread. Past it the last few characters are lost; the database is closed anyway.
            runBlocking(access.asContextElement(true)) {
                withTimeoutOrNull(saveTimeoutMs) {
                    saveSteps.forEach { step -> runStep { step() } }
                }
            }
            oldDek?.let { dek -> handOffSteps.forEach { step -> runStep { step(dek) } } }
            closeSteps.forEach { step -> runStep(step) }
        } finally {
            oldDek?.wipe()
            access.set(false)
        }
    }

    /**
     * Waits for the cleanup of the last [lock], queued or running; true when it has finished. Never from a lock
     * listener: that cleanup starts only after the listeners, so the call would wait its whole time and say false.
     */
    fun awaitCleanup(timeoutMs: Long): Boolean {
        val pending = synchronized(guard) { lastCleanup } ?: return true
        return try {
            pending.get(timeoutMs, TimeUnit.MILLISECONDS)
            true
        } catch (expectedTimeout: TimeoutException) {
            false
        }
    }

    /** True on the threads that run the cleanup steps: they may still use the database while Locked. */
    fun cleanupAccess(): Boolean = access.get() == true

    /** Runs on the cleanup thread after [lock], before the close steps; bounded by the save timeout. */
    fun addSaveStep(step: suspend () -> Unit) {
        saveSteps += step
    }

    /**
     * Security: the only way the DEK leaves this class after a lock. Runs on the cleanup thread after the save steps
     * and before the close steps, only when a DEK was open, with the array that is wiped right after: [step] must copy
     * what it needs at once and never keep the array. Used by the automatic backup (SPEC 7.3, phase 4b-4) alone.
     */
    fun addHandOffStep(step: (ByteArray) -> Unit) {
        handOffSteps += step
    }

    /** Runs on the cleanup thread after the save steps, before the DEK is wiped; always. */
    fun addCloseStep(step: () -> Unit) {
        closeSteps += step
    }

    fun addLockListener(listener: () -> Unit) = synchronized(guard) { listeners += listener }

    fun removeLockListener(listener: () -> Unit) = synchronized(guard) { listeners -= listener }

    private companion object {
        const val DEFAULT_SAVE_TIMEOUT_MS = 2_000L
    }
}

/** A failing step must not stop the next one (above all, never the DEK wipe). Nothing is logged. */
private inline fun runStep(step: () -> Unit) {
    try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
        // The next steps still run; the DEK is wiped in any case.
    }
}
