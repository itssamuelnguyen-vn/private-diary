package app.privatediary.desktop.ui

import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.ui.main.EditorState
import app.privatediary.desktop.ui.main.LockSave
import app.privatediary.desktop.ui.main.MainViewModel
import java.util.concurrent.atomic.AtomicReference

/**
 * The main screen of the app across locks (SPEC 5.2, 5.5; review phase-5c-ui #1). While unlocked it holds the one
 * [MainViewModel]. A lock ([drop]) lets go of it at once: the model drops its list and dialogs, and is held only
 * until the lock's save step ([saveStep], cleanup thread) has written the editor's text. What passes to the next
 * unlock ([open]) is only the id of the draft that was open (a UUID, no content), or, if the save failed, the text
 * itself, kept in RAM so nothing typed is lost. Thread-safe: locks come from any thread.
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

    /** The main screen now; null while locked. */
    val current: MainViewModel? get() = main

    /** Whether text a lock could not save waits for the next unlock. */
    val holdsUnsavedText: Boolean get() = unsaved != null

    /** After an unlock: a new main screen from [create] (given what the last lock passed on). */
    @Synchronized
    fun open(create: (reopenId: String?, unsaved: EditorState?) -> MainViewModel): MainViewModel =
        create(reopenId, unsaved).also {
            reopenId = null
            unsaved = null
            main = it
        }

    /** The lock listener: the main screen is dropped now; its editor text only after [saveStep]. */
    fun drop() {
        val m = synchronized(this) { main.also { main = null } } ?: return
        m.onLocked()
        leaving.set(m)
    }

    /** The lock's save step, before the outbox closes: writes the dropped screen's text and keeps what [open] needs. */
    fun saveStep(store: OutboxStore) {
        val result = leaving.getAndSet(null)?.saveForLock(store) ?: return
        val late = synchronized(this) {
            when (result) {
                is LockSave.Saved -> reopenId = result.itemId
                is LockSave.Unsaved -> unsaved = result.state
            }
            // A save step that outlived its time limit can end after the next unlock: its text goes to that screen.
            main?.takeIf { result is LockSave.Unsaved }?.also { unsaved = null }
        }
        if (late != null && result is LockSave.Unsaved) late.afterUnlock.restore(result.state)
    }
}
