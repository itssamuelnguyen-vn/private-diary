package app.privatediary.desktop.ui

import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.ui.main.EditorState
import app.privatediary.desktop.ui.main.LockSave
import app.privatediary.desktop.ui.main.MainViewModel
import java.util.concurrent.atomic.AtomicReference

/**
 * The main screen of the app across locks (SPEC 5.2, 5.5; review phase-5c-ui #1). While unlocked it holds the one
 * [MainViewModel]. A lock ([drop]) lets go of it at once: the model drops its list and dialogs, and is held only
 * until the lock's save step ([saveStep], cleanup thread) has written the editor's text. What passes to the next
 * unlock ([open]) is only the id of the draft that was open (a UUID, no content), or, if the save failed, the text
 * itself, kept in RAM so nothing typed is lost; and the confirmed destructions the lock could not finish (discards,
 * "mark as sent": ids, revisions, the package path; never content), tried again at the unlock (SPEC 5.3, 5.4).
 * Thread-safe: locks come from any thread.
 */
class MainScreenSlot {
    @Volatile
    private var main: MainViewModel? = null

    /** The screen just dropped by a lock, until its save step ran. */
    private val leaving = AtomicReference<MainViewModel?>(null)

    @Volatile
    private var reopenId: String? = null

    @Volatile
    private var unsaved: EditorState? = null

    @Volatile
    private var discards: Set<PendingDestroy> = emptySet()

    /** The main screen now; null while locked. */
    val current: MainViewModel? get() = main

    /** A lock has dropped the screen and its save step has not said yet what became of the text. */
    @Volatile
    private var ending = false

    /** Whether text a lock could not save, or is still saving, waits for the next unlock. */
    val holdsUnsavedText: Boolean get() = unsaved != null || ending

    /** Whether discards the last lock could not finish wait for the next unlock. */
    val holdsPendingDiscards: Boolean get() = discards.isNotEmpty()

    /** After an unlock: a new main screen from [create] (given what the last lock passed on). */
    @Synchronized
    fun open(
        create: (reopenId: String?, unsaved: EditorState?, discards: Set<PendingDestroy>) -> MainViewModel,
    ): MainViewModel =
        create(reopenId, unsaved, discards).also {
            reopenId = null
            unsaved = null
            discards = emptySet()
            main = it
        }

    /** The lock listener: the main screen is dropped now; its editor text only after [saveStep]. */
    fun drop() {
        val m = synchronized(this) { main.also { main = null } } ?: return
        ending = true
        m.onLocked()
        leaving.set(m)
    }

    /**
     * The lock's save step, before the outbox closes: finishes the dropped screen's confirmed discards, writes its
     * text, and keeps what [open] needs. The text is written whatever the discards threw (an Error still goes up
     * afterwards); a discard not done keeps its id for the next unlock.
     */
    fun saveStep(store: OutboxStore) {
        val m = leaving.getAndSet(null) ?: return
        var failed = m.discards.pendingSteps()
        try {
            failed = m.discards.finishForLock(store)
        } finally {
            handOn(m.saveForLock(store), failed)
        }
    }

    /** Keeps for [open] what the save step gives: the text or the id of the open draft, and discards not done. */
    private fun handOn(result: LockSave, failed: Set<PendingDestroy>) {
        val late = synchronized(this) {
            when (result) {
                is LockSave.Saved -> reopenId = result.itemId
                is LockSave.Unsaved -> unsaved = result.state
            }
            discards = discards + failed
            // A save step that outlived its time limit can end after the next unlock: what it hands on goes to that
            // screen.
            main?.also {
                if (result is LockSave.Unsaved) unsaved = null
                discards = emptySet()
            }
        }
        ending = false
        if (late == null) return
        if (result is LockSave.Unsaved) late.afterUnlock.restoreLate(result.state)
        if (failed.isNotEmpty()) late.discards.retry(failed)
    }
}
