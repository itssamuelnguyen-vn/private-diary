package app.privatediary.desktop.ui

import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.ui.main.EditorState
import app.privatediary.desktop.ui.main.LockSave
import app.privatediary.desktop.ui.main.MainViewModel
import java.util.concurrent.atomic.AtomicInteger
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
    private val leaving = AtomicReference<Dropped?>(null)

    /** [number] counts the locks: a save step may end after the one of a later lock. */
    private class Dropped(val main: MainViewModel, val number: Int)

    private var lastDrop = 0

    /** Drafts discarded on a screen, with the number of the lock that ended it (ids only). */
    private val discardedIn = HashMap<String, Int>()

    @Volatile
    private var reopenId: String? = null

    @Volatile
    private var unsaved: EditorState? = null

    @Volatile
    private var discards: Set<PendingDestroy> = emptySet()

    /** The main screen now; null while locked. */
    val current: MainViewModel? get() = main

    /** Text of older locks: their draft may have changed since, so it never goes into the editor ([LateText]). */
    @Volatile
    private var late: List<EditorState> = emptyList()

    /** A lock's save step made a draft of its own of late text: told after the unlock. */
    private var copied = false

    /** Locks that dropped a screen and whose save step has not said yet what became of the text. */
    private val ending = AtomicInteger()

    /** Whether text a lock could not save, or is still saving, waits for the next unlock. */
    val holdsUnsavedText: Boolean get() = unsaved != null || late.isNotEmpty() || ending.get() > 0

    /** Whether discards the last lock could not finish wait for the next unlock. */
    val holdsPendingDiscards: Boolean get() = discards.isNotEmpty()

    /** The discards the last lock could not finish, kept for the next unlock (review 7e-D L4: told when closing). */
    val pendingDiscards: Set<PendingDestroy> get() = discards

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
            if (copied) it.afterUnlock.tellRecovered()
            copied = false
            if (late.isNotEmpty()) it.afterUnlock.restoreLate(late)
            late = emptyList()
        }

    /** The lock listener: the main screen is dropped now; its editor text only after [saveStep]. */
    fun drop() {
        val dropped = synchronized(this) {
            val m = main ?: return
            main = null
            lastDrop++
            ending.incrementAndGet()
            m.editor.late.discarded.forEach { discardedIn[it] = lastDrop }
            Dropped(m, lastDrop)
        }
        dropped.main.onLocked()
        leaving.set(dropped)
    }

    /**
     * The lock's save step, before the outbox closes: finishes the dropped screen's confirmed discards, writes its
     * text, and keeps what [open] needs. The text is written whatever the discards threw (an Error still goes up
     * afterwards); a discard not done keeps its id for the next unlock.
     */
    fun saveStep(store: OutboxStore) {
        val dropped = leaving.getAndSet(null) ?: return
        val m = dropped.main
        var failed = m.discards.pendingSteps()
        try {
            failed = m.discards.finishForLock(store)
        } finally {
            try {
                handOn(dropped, m.saveForLock(store), failed)
            } finally {
                ending.decrementAndGet()
            }
        }
    }

    /**
     * Keeps for [open] what the save step gives: the text or the id of the open draft, and discards not done. A save
     * step that outlived its time limit can end after the next unlock, or after the next lock too: its text is then
     * late, and goes to the screen that is open, if any.
     */
    private fun handOn(dropped: Dropped, result: LockSave, failed: Set<PendingDestroy>) {
        val left = dropped.main.editor.late
        var texts = left.left
        val open = synchronized(this) {
            val own = (result as? LockSave.Unsaved)?.state
            if (main == null && dropped.number == lastDrop) {
                reopenId = (result as? LockSave.Saved)?.itemId
                unsaved = own
            } else if (own != null) {
                texts = texts + own
            }
            // What was discarded on a later screen does not come back.
            texts = texts.filter { (discardedIn[it.itemId] ?: 0) <= dropped.number }
            val now = main
            if (now == null) {
                late = late + texts
                copied = copied || left.copiedAtLock
                discards = discards + failed
                return
            }
            // Still under the lock: a lock of that screen coming now finds the text in it.
            if (left.copiedAtLock) now.afterUnlock.tellRecovered()
            if (texts.isNotEmpty()) now.afterUnlock.restoreLate(texts)
            now
        }
        if (failed.isNotEmpty()) open.discards.retry(failed)
    }
}
