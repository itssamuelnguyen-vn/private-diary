package app.privatediary.domain

import app.privatediary.security.SessionManager

/**
 * SPEC 7.3 (fix/autolock-during-picker): system pickers that the app opens, across an auto-lock.
 *
 * Opening a picker puts the app in the background; past the auto-lock timeout (SPEC 6.6) the session locks and the
 * screen that asked is dropped, so a result that comes back later has nowhere to go. "Choose where to save"
 * ([Kind.CREATE]) has already created an empty document by then: it is registered at the Activity level so its
 * result always arrives here, and a result for a session that has locked since [expect] (or for nobody) is deleted at
 * once, which needs only the access the picker granted, no key. The DEK is never kept longer than the timeout.
 *
 * A one-time [Notice] tells the user after the unlock. It holds at most a file name, never diary content, and lives
 * in RAM only: if Android kills the process while in the background, the result never comes and the known limit of
 * SPEC 7.3 stays (the document cannot be deleted).
 *
 * Main thread only (the Activity result callback, the lock listener, the screens).
 */
class PickerGate(private val session: SessionManager, private val documents: BackupDocuments) {
    enum class Kind {
        /** Creates a document as soon as the user picks a place (CreateDocument). */
        CREATE,

        /** Creates nothing (OpenDocument, OpenDocumentTree). */
        OPEN,
    }

    /** What to tell the user once, after the unlock. */
    sealed interface Notice {
        /** A backup stopped by the lock; its empty document was deleted, or could not be ([deleted] false). */
        data class CreatedDocumentDeleted(val name: String?, val deleted: Boolean) : Notice

        /** A picker that creates nothing was left by the lock. */
        data object PickerCancelled : Notice
    }

    private class Pending(val kind: Kind, val generation: Long, val receiver: (String?) -> Unit)

    private var pending: Pending? = null
    private var notice: Notice? = null

    init {
        session.addLockListener(::onLock)
    }

    /** Call right before launching a picker; [receiver] gets the result only if no lock happens before it. */
    fun expect(kind: Kind, receiver: (String?) -> Unit) {
        pending = Pending(kind, session.lockGeneration(), receiver)
    }

    /** An [Kind.OPEN] picker answered (the screen got its result through its own launcher). */
    fun delivered() {
        if (pending?.kind == Kind.OPEN) pending = null
    }

    /** The Activity-level result of "choose where to save": [uri] null when the user cancelled. */
    fun onCreated(uri: String?) {
        val asked = pending?.takeIf { it.kind == Kind.CREATE }
        pending = null
        val current = asked != null && asked.generation == session.lockGeneration() && session.isUnlocked()
        when {
            current -> asked?.receiver?.invoke(uri)
            uri == null -> if (asked != null) notice = Notice.PickerCancelled
            else -> {
                val name = documents.displayName(uri)
                val deleted = documents.delete(uri) != DeleteResult.FAILED
                notice = Notice.CreatedDocumentDeleted(name, deleted)
            }
        }
    }

    /** The notice to show after the unlock, once; null when there is none. */
    fun takeNotice(): Notice? = notice.also { notice = null }

    private fun onLock() {
        // An open picker creates nothing: say it was left. A save picker waits for its result, to delete the document.
        if (pending?.kind == Kind.OPEN) {
            pending = null
            notice = Notice.PickerCancelled
        }
    }

    private fun SessionManager.isUnlocked(): Boolean =
        state.value == app.privatediary.security.SessionState.Unlocked
}
