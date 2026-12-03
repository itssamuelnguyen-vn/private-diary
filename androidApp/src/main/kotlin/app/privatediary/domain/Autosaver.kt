package app.privatediary.domain

import java.util.concurrent.CopyOnWriteArraySet
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared autosave (SPEC 4.4): [edit] keeps the latest value and saves it 2 s after the last edit; [flush] saves the
 * pending value at once (app to the background, before the lock, SPEC 6.6). A value is pending until a save of it
 * succeeded, so a failed save loses nothing.
 *
 * The database is the source of truth: an editor keeps only the entry id in saved state and reloads the text from
 * the database (never `rememberSaveable`/SavedState for the content).
 */
class Autosaver<T : Any>(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val save: suspend (T) -> Unit,
) {
    private val mutex = Mutex()

    @Volatile
    private var pending: T? = null
    private var debounce: Job? = null

    fun edit(value: T) {
        pending = value
        debounce?.cancel()
        debounce = scope.launch(dispatcher) {
            delay(debounceMs)
            flush()
        }
    }

    /** Saves the pending value now, if any. Throws if the save fails (the value stays pending). */
    suspend fun flush() {
        mutex.withLock {
            val value = pending ?: return
            save(value)
            if (pending === value) pending = null
        }
    }

    companion object {
        const val DEBOUNCE_MS = 2_000L
    }
}

/** Every open editor's [Autosaver], flushed together before the lock and when the app goes to the background. */
class AutosaveRegistry {
    private val savers = CopyOnWriteArraySet<Autosaver<*>>()

    fun register(saver: Autosaver<*>) {
        savers += saver
    }

    fun unregister(saver: Autosaver<*>) {
        savers -= saver
    }

    /** Flushes every saver; one failing does not stop the others. Cancellation (the lock timeout) does. */
    suspend fun flushAll() {
        savers.forEach { saver ->
            try {
                saver.flush()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
                // Still pending in that saver; the next flush retries it. Nothing is logged.
            }
        }
    }
}
