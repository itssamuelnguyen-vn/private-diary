package app.privatediary.domain

import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * SPEC 7.3 (fix/autolock-during-picker): system pickers that the app opens, across an auto-lock.
 *
 * Opening a picker puts the app in the background; past the auto-lock timeout (SPEC 6.6) the session locks and the
 * screen that asked is dropped, so a result that comes back later has nowhere to go. "Choose where to save"
 * ([Kind.CREATE]) has already created an empty document by then. It is registered at the Activity level, so its
 * result always arrives here, also in a new process after Android killed the app in the background (the Activity
 * result registry is restored). A result for a session that has locked since [expect], or for nobody, is cleaned up
 * without any key: the document is deleted only if the provider reports it exactly empty; anything else is an
 * existing file the user chose to overwrite, and is kept (review fix-trash-purge-and-picker #1). The DEK is never
 * kept longer than the timeout.
 *
 * A one-time [Notice] tells the user after the unlock. It holds at most a file name, never diary content, and lives
 * in RAM only.
 *
 * [expect], [delivered] and [onCreated] run on the main thread (Activity callbacks, screens); provider calls run in
 * [io] (review #4); the lock listener and [takeNotice] may run on any thread.
 */
class PickerGate(
    private val session: SessionManager,
    private val documents: BackupDocuments,
    private val io: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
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

        /** A backup stopped by the lock; the file chosen was an existing one (or of unknown size): kept as it was. */
        data class ExistingDocumentKept(val name: String?) : Notice

        /** A picker that creates nothing was left by the lock. */
        data object PickerCancelled : Notice
    }

    private class Pending(val generation: Long, val receiver: (String?) -> Unit)

    // One slot per kind (review #2): an open picker never takes the place of a pending save picker.
    private val pendingCreate = AtomicReference<Pending?>(null)
    private val pendingOpen = AtomicReference<Pending?>(null)
    private val notice = AtomicReference<Notice?>(null)

    init {
        session.addLockListener(::onLock)
    }

    /**
     * Call right before launching a picker; [receiver] gets the result only if no lock happens before it. False for
     * a save picker while another one is pending (a double tap): do not launch it, its result would be ambiguous.
     */
    fun expect(kind: Kind, receiver: (String?) -> Unit): Boolean {
        val pending = Pending(session.lockGeneration(), receiver)
        return when (kind) {
            Kind.CREATE -> pendingCreate.compareAndSet(null, pending)
            Kind.OPEN -> true.also { pendingOpen.set(pending) }
        }
    }

    /**
     * An [Kind.OPEN] picker answered (the screen got its result through its own launcher). True when the result may
     * be used: the picker was opened in the current session and the app is unlocked (phase 3a: a photo picked across
     * a lock and an unlock is dropped, never added to an entry of the new session).
     */
    fun delivered(): Boolean {
        val asked = pendingOpen.getAndSet(null)
        return asked != null && asked.generation == session.lockGeneration() &&
            session.state.value == SessionState.Unlocked
    }

    /** The Activity-level result of "choose where to save": [uri] null when the user cancelled. */
    fun onCreated(uri: String?) {
        val asked = pendingCreate.getAndSet(null)
        val current = asked != null && asked.generation == session.lockGeneration() &&
            session.state.value == SessionState.Unlocked
        when {
            current -> asked?.receiver?.invoke(uri)
            uri == null -> if (asked != null) notice.set(Notice.PickerCancelled)
            else -> io.launch { notice.set(cleanUp(uri)) }
        }
    }

    /** The notice to show after the unlock, once; null when there is none. */
    fun takeNotice(): Notice? = notice.getAndSet(null)

    private fun cleanUp(uri: String): Notice {
        val name = documents.displayName(uri)
        if (documents.size(uri) != 0L) return Notice.ExistingDocumentKept(name)
        val deleted = documents.delete(uri) != DeleteResult.FAILED
        return Notice.CreatedDocumentDeleted(name, deleted)
    }

    private fun onLock() {
        // An open picker creates nothing: say it was left. A save picker waits for its result, to clean up.
        if (pendingOpen.getAndSet(null) != null) notice.set(Notice.PickerCancelled)
    }
}
