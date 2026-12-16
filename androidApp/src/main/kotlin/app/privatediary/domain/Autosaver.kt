package app.privatediary.domain

import java.util.concurrent.CopyOnWriteArraySet
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Something typed that may not be in the database yet (SPEC 4.4). */
interface UnsavedWork {
    val hasUnsaved: Boolean

    /** Saves what is pending now, if anything. Throws if the save fails: it is then still pending. */
    suspend fun flush()

    /** Drops what is pending; only when the user chose to. */
    fun discard()
}

/**
 * Shared autosave (SPEC 4.4): [edit] keeps the latest value and saves it 2 s after the last edit, and at least every
 * 10 s while the edits never stop; [flush] saves the pending value at once (app to the background, before the lock,
 * SPEC 6.6). A value is pending until a save of it succeeded, so a failed save loses nothing: [failed] tells the
 * screen, and it is tried again at the next edit and every 10 s.
 *
 * The database is the source of truth: an editor keeps only the entry id in saved state and reloads the text from
 * the database (never `rememberSaveable`/SavedState for the content).
 */
class Autosaver<T : Any>(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val maxWaitMs: Long = MAX_WAIT_MS,
    private val save: suspend (T) -> Unit,
) : UnsavedWork {
    private val mutex = Mutex()
    private val mutableFailed = MutableStateFlow(false)

    @Volatile
    private var pending: T? = null
    private var debounce: Job? = null
    private var deadline: Job? = null

    /** The last save failed and its value is still pending. */
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

    /** The value not saved yet, if any. */
    val unsaved: T? get() = pending
    override val hasUnsaved: Boolean get() = pending != null

    fun edit(value: T) {
        pending = value
        debounce?.cancel()
        debounce = scope.launch(dispatcher) {
            delay(debounceMs)
            trySave()
        }
        // Not restarted by the next edits: someone who never pauses is saved too.
        if (deadline?.isActive != true) {
            deadline = scope.launch(dispatcher) {
                while (pending != null) {
                    delay(maxWaitMs)
                    trySave()
                }
            }
        }
    }

    override suspend fun flush() {
        mutex.withLock {
            val value = pending ?: return
            try {
                save(value)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: only noted here
                mutableFailed.value = true
                throw e
            }
            mutableFailed.value = false
            if (pending === value) pending = null
        }
    }

    /** [flush], but a failure is only told by the result and by [failed]. */
    suspend fun trySave(): Boolean = try {
        flush()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) { // kept pending, told by [failed]; not logged
        false
    }

    override fun discard() {
        pending = null
        mutableFailed.value = false
    }

    companion object {
        const val DEBOUNCE_MS = 2_000L
        const val MAX_WAIT_MS = 10_000L
    }
}

/**
 * The unsaved work of every open editor, flushed together before the lock and when the app goes to the background.
 *
 * The lock drops the screens before its save step runs (SPEC 6.6). An editor that goes with something unsaved is
 * therefore [release]d, not forgotten: its work stays here until a flush saves it, which drops it from RAM. If the
 * lock could not save it, it stays [waiting] for the next unlock (SPEC 4.4, like the desktop, SPEC 5.2); it is never
 * written anywhere else.
 */
class AutosaveRegistry {
    private val open = CopyOnWriteArraySet<UnsavedWork>()
    private val released = CopyOnWriteArraySet<UnsavedWork>()
    private val mutableRecovered = MutableStateFlow(false)

    /** Text was kept as an entry of its own, because its entry had changed (SPEC 4.4): to be told once. No content. */
    val recovered: StateFlow<Boolean> = mutableRecovered.asStateFlow()

    fun noteRecovered() {
        mutableRecovered.value = true
    }

    /** The user has read about [recovered]. */
    fun forgetRecovered() {
        mutableRecovered.value = false
    }

    /** Work of editors that are gone, still not saved. */
    val waiting: List<UnsavedWork> get() = released.filter { it.hasUnsaved }

    fun register(work: UnsavedWork) {
        open += work
    }

    /** The editor of [work] is gone. */
    fun release(work: UnsavedWork) {
        // Added before it is removed: a flush running now sees it in one of the two.
        if (work.hasUnsaved) released += work
        open -= work
    }

    /** Takes [work] out of [waiting]: an editor shows it again and is responsible for it from now on. */
    fun take(work: UnsavedWork) {
        released -= work
    }

    /** Drops all unsaved text, shown or waiting: the diary it belongs to is being deleted (SPEC 4.15). */
    fun discardAll() {
        (open + released).forEach(UnsavedWork::discard)
        released.clear()
        forgetRecovered()
    }

    /** Flushes everything; one failing does not stop the others. Cancellation (the lock timeout) does. */
    suspend fun flushAll() {
        (open + released).forEach { work ->
            try {
                work.flush()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
                // Still pending there; the next flush retries it. Nothing is logged.
            }
            if (!work.hasUnsaved) released -= work
        }
    }
}
