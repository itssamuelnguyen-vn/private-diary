package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.ui.S
import java.io.IOException

/** What became of [LateText]. */
enum class Restored {
    /** Back in its own draft. */
    SAVED,

    /** A draft of its own: its draft had changed, is open, or is gone. */
    COPY,
}

/**
 * Text of a lock whose save step failed only after the next unlock, when the user may be writing again (SPEC 5.2). It
 * never goes through the editor, so it cannot take the place of what is written there, and it waits here until it is
 * in the outbox, where the save step of the next lock finds it ([finish]). It never overwrites a draft that changed
 * meanwhile: it then becomes a draft of its own ("Bản khôi phục", SPEC 4.4). Thread-safe.
 */
class LateText {
    private var text: EditorState? = null

    /** Destroyed on purpose since the unlock: their text must not come back. */
    private val discarded = HashSet<String>()

    val isHeld: Boolean
        @Synchronized get() = text != null

    @Synchronized
    fun hold(state: EditorState) {
        if (state.itemId !in discarded) text = state
    }

    /** The user discarded the draft [itemId]. */
    @Synchronized
    fun discard(itemId: String) {
        discarded += itemId
        if (text?.itemId == itemId) text = null
    }

    /**
     * Writes it into [store]; null when nothing waits. [openId]: the draft open in the editor, which is left alone.
     * Throws the errors of the store, and then still holds it.
     */
    @Synchronized
    fun write(store: OutboxStore, openId: String?): Restored? {
        val t = text ?: return null
        val id = t.itemId
        val stored = id?.let { store.contentOrNull(it) }
        val restored = when {
            id == null -> Restored.SAVED.also { store.newDraft(t.content()) }
            stored != null && stored == t.base && id != openId -> Restored.SAVED.also { store.save(id, t.content()) }
            else -> Restored.COPY.also { store.newDraft(t.asCopy(keepTags = stored == null).content()) }
        }
        text = null
        return restored
    }

    /** The last try of a lock, after the open draft ([own]): what still is not written goes on to the next unlock. */
    @Synchronized
    fun finish(store: OutboxStore, own: LockSave): LockSave = try {
        write(store, openId = null)
        own
    } catch (expected: OutboxException) {
        handOver(own)
    } catch (expected: IOException) {
        handOver(own)
    }

    /** Only one text goes on: what was written last comes first. */
    private fun handOver(own: LockSave): LockSave {
        val t = text
        text = null
        return if (own is LockSave.Saved && t != null) LockSave.Unsaved(t) else own
    }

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
private fun EditorState.asCopy(keepTags: Boolean) = copy(
    itemId = null,
    draftState = DraftState.DRAFT,
    title = if (title.isBlank()) S.RECOVERED_UNTITLED.text else S.RECOVERED_TITLE.format(title),
    tags = if (keepTags) tags else emptyList(),
    attachments = emptyList(),
    base = null,
)
