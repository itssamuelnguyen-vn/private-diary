package app.privatediary.desktop.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Base of the screen state holders: blocking core calls (Argon2id, file I/O) run on [io]; results come back on the
 * [scope]'s dispatcher (the UI thread in the app, a test dispatcher in tests).
 */
abstract class ScreenModel(protected val scope: CoroutineScope, protected val io: CoroutineDispatcher) {
    /**
     * The app locked and this screen was dropped ([markDropped]): results of work started before arrive too late and
     * are thrown away, so nothing fills the dropped screen again (SPEC 5.2, 5.5).
     */
    @Volatile
    protected var dropped: Boolean = false
        private set

    protected fun markDropped() {
        dropped = true
    }

    /** Runs [work] on [io], then [done] with its result on the scope's thread (not once the screen is dropped). */
    protected fun <T> background(work: () -> T, done: (T) -> Unit): Job = scope.launch {
        val result = withContext(io) { work() }
        if (!dropped) done(result)
    }
}
