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
    /** Runs [work] on [io], then [done] with its result on the scope's thread. */
    protected fun <T> background(work: () -> T, done: (T) -> Unit): Job = scope.launch {
        done(withContext(io) { work() })
    }
}
