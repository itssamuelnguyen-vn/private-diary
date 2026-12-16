package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.ui.S

/** What became of text a lock could not save. */
enum class Restored {
    /** Back in its own draft. */
    SAVED,

    /** A draft of its own: its draft had changed, is open, or is gone. */
    COPY,
}

/**
 * Text of an earlier lock whose save step ended only after the next unlock, when the user may be writing again (SPEC
 * 5.2). It never goes through the editor, so it cannot take the place of what is written there, and it waits here
 * until it is in the outbox, where the save step of the next lock finds it ([finish]). It never overwrites a draft
 * that changed meanwhile: it then becomes a draft of its own ("Bản khôi phục", SPEC 4.4). Thread-safe; only [write]
 * and [finish] wait for the disk, never [hold], [discard] or [isHeld] (the screen's thread).
 */
class LateText {
    private val guard = Any()

    /** Held while writing: one write at a time. */
    private val writing = Any()

    @Volatile
    private var texts: List<EditorState> = emptyList()

    @Volatile
    private var mutableDiscarded: Set<String> = emptySet()

    /** Destroyed on purpose since the unlock: their text must not come back. */
    val discarded: Set<String> get() = mutableDiscarded

    val isHeld: Boolean get() = texts.isNotEmpty()

    fun hold(state: EditorState) = synchronized(guard) {
        if (state.itemId !in mutableDiscarded) texts = texts + state
    }

    /** The user discarded the draft [itemId]. */
    fun discard(itemId: String) = synchronized(guard) {
        mutableDiscarded = mutableDiscarded + itemId
        texts = texts.filterNot { it.itemId == itemId }
    }

    /**
     * Writes all of it into [store]; null when nothing was written. [isOpen]: whether a draft is in the editor, or on
     * its way there; it is then left alone. What cannot be written stays here ([isHeld]) and stops nothing else.
     */
    fun write(store: OutboxStore, isOpen: (String) -> Boolean): Restored? = synchronized(writing) {
        val done = texts.mapNotNull { t ->
            try {
                writeOne(store, t, isOpen)
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                null // Boundary, also of the lock's save step: whatever went wrong, this text is not written.
            }
        }
        if (Restored.COPY in done) Restored.COPY else done.firstOrNull()
    }

    private fun writeOne(store: OutboxStore, t: EditorState, isOpen: (String) -> Boolean): Restored? {
        val id = t.itemId
        val stored = id?.let { store.contentOrNull(it) }
        if (texts.none { it === t }) return null // discarded meanwhile
        val restored = try {
            when {
                id == null -> Restored.SAVED.also { store.newDraft(t.content()) }
                stored != null && stored == t.base && !isOpen(id) -> Restored.SAVED.also { store.save(id, t.content()) }
                else -> Restored.COPY.also { store.newDraft(t.asCopy(keepTags = stored == null).content()) }
            }
        } catch (expected: OutboxException.InvalidDraft) {
            // A tag the outbox refuses: nobody can correct it here, so the text is kept without its tags.
            Restored.COPY.also { store.newDraft(t.asCopy(keepTags = false).content()) }
        }
        synchronized(guard) { texts = texts.filterNot { it === t } }
        return restored
    }

    /**
     * The last try of a lock, after the open draft ([ownId]: its id when it could not be written, so it is left
     * alone). What still is not written stays here ([left]), for the screen of the next unlock.
     */
    fun finish(store: OutboxStore, ownId: String?) {
        copiedAtLock = write(store) { it == ownId } == Restored.COPY
    }

    /** What is still not written. */
    val left: List<EditorState> get() = texts

    /** The lock's save step made a draft of its own of some of it: told after the next unlock. */
    @Volatile
    var copiedAtLock = false
        private set

    override fun toString(): String = "LateText(***)"
}

/** What the outbox holds of [itemId]; null when the draft is gone or damaged. */
internal fun OutboxStore.contentOrNull(itemId: String) = try {
    load(itemId).content
} catch (expected: OutboxException.NotFound) {
    null
} catch (expected: OutboxException.Corrupted) {
    null
}

/** Photos stay with the first draft, and so do the tags while it exists (SPEC 4.4). */
internal fun EditorState.asCopy(keepTags: Boolean) = copy(
    itemId = null,
    draftState = DraftState.DRAFT,
    title = if (title.isBlank()) S.RECOVERED_UNTITLED.text else S.RECOVERED_TITLE.format(title),
    tags = if (keepTags) tags else emptyList(),
    attachments = emptyList(),
    base = null,
)
