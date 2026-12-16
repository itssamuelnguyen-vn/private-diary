package app.privatediary.desktop.ui

import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.ui.main.MainViewModel
import app.privatediary.desktop.ui.main.SaveStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Closing the window while text exists in RAM only (SPEC 5.2; review phase-3f-1 #2): a draft that cannot be saved, or
 * what the last lock could not save. The user is then asked; nothing is given up without a yes to that question.
 */
class CloseGuard(
    private val session: DesktopSession,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val openMain: () -> MainViewModel?,
    private val heldByLock: () -> Boolean,
) {
    private val mutableAsking = MutableStateFlow(false)

    /** The question is on the screen. */
    val asking: StateFlow<Boolean> = mutableAsking.asStateFlow()

    /** The window is being closed: true when nothing is lost. Otherwise the question is shown, also if asked again. */
    suspend fun mayClose(): Boolean {
        if (mutableAsking.value) return false
        mutableAsking.value = wouldLoseText()
        return !mutableAsking.value
    }

    fun stay() {
        mutableAsking.value = false
    }

    /** Saves first. Asked beside the caller: a disk that does not answer in time counts as text that is not saved. */
    private suspend fun wouldLoseText(): Boolean {
        val answer = scope.async { openMain()?.let { saveFails(it) } ?: withContext(io) { lockHoldsText() } }
        return try {
            withTimeoutOrNull(WAIT_MS) { answer.await() } ?: true
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            true // whatever went wrong, the text is not known to be saved
        }
    }

    private suspend fun saveFails(main: MainViewModel): Boolean {
        main.editor.save()
        if (main.editor.late.isHeld) return true
        return when (main.editor.state.value?.saveStatus) {
            SaveStatus.SAVED -> heldByLock() // an older lock may still be saving another draft
            SaveStatus.FAILED -> true
            // Nothing open, or the app locked meanwhile: the text is then with the lock.
            SaveStatus.UNSAVED, null -> withContext(io) { lockHoldsText() }
        }
    }

    /** The lock may still be saving: waits for that, and does not trust one that takes too long. */
    private fun lockHoldsText(): Boolean = !session.awaitCleanup(WAIT_MS) || heldByLock()

    private companion object {
        const val WAIT_MS = 3_000L
    }
}
