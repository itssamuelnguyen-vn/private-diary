package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.Draft
import app.privatediary.desktop.outbox.DraftContent
import app.privatediary.desktop.outbox.OutboxStore

/**
 * Writes the editor's draft into the outbox (SPEC 5.2 autosave, 5.3). Each edit bumps a version; a save writes the
 * newest state it sees and records the version it saw, so an edit that lands during a save is saved by the next
 * one and nothing typed is ever marked saved by mistake. A new draft is created at its first save
 * ([OutboxStore.newDraft]) and keeps that id. Saves are serialized: the autosave (IO thread) and the save step of a
 * lock (cleanup thread) never write the same draft twice at once, and a new draft is never created twice.
 */
class DraftSaver(private val current: () -> EditorState?) {
    private val lock = Any()

    @Volatile
    private var editVersion = 0L
    private var savedVersion = 0L
    private var savedItemId: String? = null
    private var savedContent: DraftContent? = null

    /** Called on every content edit, after the editor state changed. */
    fun onEdited() {
        synchronized(lock) { editVersion++ }
    }

    /**
     * A different draft is shown, which the outbox holds as [content] (null: not yet): nothing of it is unsaved. Waits
     * for a save in progress; returns the id of the draft that was shown, which that save may just have given it.
     * [unsaved]: what is shown is not what the outbox holds.
     */
    fun reset(itemId: String?, content: DraftContent? = null, unsaved: Boolean = false): String? = synchronized(lock) {
        val before = savedItemId
        editVersion = if (unsaved) 1 else 0
        savedVersion = 0
        savedItemId = itemId
        savedContent = content
        before
    }

    val hasUnsaved: Boolean get() = synchronized(lock) { editVersion != savedVersion }

    /**
     * Saves the current state into [store] if it changed since the last save, or, with [createIfNew], if the draft
     * does not exist in the outbox yet (an image is being added to an empty new draft); returns the saved draft, or
     * null when there was nothing to save. Throws the store's errors (`OutboxException`).
     */
    fun save(store: OutboxStore, createIfNew: Boolean = false): Draft? = synchronized(lock) {
        val version = editVersion
        val state = current() ?: return null
        val id = state.itemId ?: savedItemId
        if (version == savedVersion && !(createIfNew && id == null)) return null
        val draft = if (id == null) store.newDraft(state.content()) else store.save(id, state.content())
        savedItemId = draft.itemId
        savedVersion = version
        savedContent = draft.content
        draft
    }

    /** What the outbox held of this draft when it was last read or written here. */
    val base: DraftContent? get() = synchronized(lock) { savedContent }

    /** The id given at the first save of a new draft (null until then). */
    val itemId: String? get() = synchronized(lock) { savedItemId }
}
