package app.privatediary.desktop.ui

import app.privatediary.desktop.outbox.PendingDestroy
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
import java.nio.file.Path

/**
 * Closing the window while text exists in RAM only (SPEC 5.2; review phase-3f-1 #2): a draft that cannot be saved, or
 * what the last lock could not save. The user is then asked; nothing is given up without a yes to that question.
 *
 * Also while confirmed destructions are not done yet (review 7e-D L4: discards, "mark as sent", removed images, an
 * exported package to delete; SPEC 5.3, 5.4): they live in RAM only, so closing would drop them silently. The question
 * then says so and names the package files to delete by hand.
 */
/** Destructions not done yet when the window is being closed: how many drafts or images, and the package files. */
data class PendingAtClose(val steps: Int, val packages: List<Path>)

class CloseGuard(
    private val session: DesktopSession,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val openMain: () -> MainViewModel?,
    private val heldByLock: () -> Boolean,
    private val pendingDestroys: () -> Set<PendingDestroy> = { emptySet() },
) {
    private val mutableAsking = MutableStateFlow(false)
    private val mutableLosesText = MutableStateFlow(false)
    private val mutablePending = MutableStateFlow<PendingAtClose?>(null)

    /** The question is on the screen. */
    val asking: StateFlow<Boolean> = mutableAsking.asStateFlow()

    /** While [asking]: whether text would be lost. */
    val losesText: StateFlow<Boolean> = mutableLosesText.asStateFlow()

    /** While [asking]: the destructions that would not be done, or null. */
    val pending: StateFlow<PendingAtClose?> = mutablePending.asStateFlow()

    /** The window is being closed: true when nothing is lost. Otherwise the question is shown, also if asked again. */
    suspend fun mayClose(): Boolean {
        if (mutableAsking.value) return false
        val loses = wouldLoseText()
        val pending = pendingNow()
        mutableLosesText.value = loses
        mutablePending.value = pending
        mutableAsking.value = loses || pending != null
        return !mutableAsking.value
    }

    fun stay() {
        mutableAsking.value = false
    }

    private fun pendingNow(): PendingAtClose? {
        val steps = pendingDestroys()
        if (steps.isEmpty()) return null
        val packages = steps.filterIsInstance<PendingDestroy.Package>().map { it.file }
        return PendingAtClose(steps.size - packages.size, packages)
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
