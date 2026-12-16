package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.Draft
import app.privatediary.desktop.outbox.DraftAttachment
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.ScreenModel
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The editor pane (SPEC 5.2): one draft at a time, autosaved (encrypted) [AUTOSAVE_DELAY_MS] after the last edit,
 * on Ctrl+S, before another draft is opened, and by the lock's save step ([saveForLock]) when the app locks.
 * [onChanged] runs after a save or a state change (the outbox list refreshes).
 */
class EditorViewModel(
    private val session: DesktopSession,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    private val zone: () -> ZoneId,
    private val today: () -> LocalDate,
    private val onChanged: () -> Unit,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow<EditorState?>(null)
    private val saver = DraftSaver { mutableState.value }
    private var autosave: Job? = null

    @Volatile
    private var closed = false

    /** Counts the openings ([EditorState.opening]); only touched on the scope's thread. */
    private var openings = 0

    val state: StateFlow<EditorState?> = mutableState.asStateFlow()

    /** The app locked since this editor opened: nothing it gets any more (a file dialog's result) may be used. */
    val isLocked: Boolean get() = closed

    /** Shows [draft] (already loaded by the caller); not once the app locked. */
    fun open(draft: Draft) {
        if (closed) return
        val c = draft.content
        saver.reset(draft.itemId, c)
        mutableState.value = EditorState(
            itemId = draft.itemId,
            draftState = draft.state,
            title = c.title,
            body = TextFieldValue(c.body),
            entryDate = runCatching { LocalDate.parse(c.entryDate) }.getOrDefault(today()),
            tzOffsetMin = c.tzOffsetMin,
            mood = c.mood,
            favorite = c.isFavorite,
            tags = c.tags,
            attachments = draft.attachments,
            opening = ++openings,
        )
    }

    /** Ctrl+N: an empty draft for today; it is created in the outbox at its first save. */
    fun startNew() {
        if (closed) return
        saver.reset(null)
        val offsetMin = zone().rules.getOffset(java.time.Instant.now()).totalSeconds / SECONDS_PER_MINUTE
        mutableState.value = EditorState(
            itemId = null, draftState = DraftState.DRAFT, title = "", body = TextFieldValue(""),
            entryDate = today(), tzOffsetMin = offsetMin, mood = null, favorite = false, tags = emptyList(),
            opening = ++openings,
        )
    }

    /**
     * Closes the pane (after a discard). Returns the id of its draft, also when its first save was just being written
     * and the pane does not know it yet.
     */
    fun clear(): String? {
        autosave?.cancel()
        mutableState.value = null
        return saver.reset(null)
    }

    fun edit(change: EditorChange) {
        val before = mutableState.value ?: return
        val after = before.apply(change)
        if (after === before) return
        mutableState.value = after
        if (after.saveStatus == SaveStatus.UNSAVED && before.contentDiffers(after)) {
            saver.onEdited()
            autosave?.cancel()
            autosave = scope.launch {
                delay(AUTOSAVE_DELAY_MS)
                persist()
            }
        }
    }

    /**
     * Ctrl+S, and before anything that needs the draft on disk. Returns the item id (null if nothing to save). With
     * [createIfNew] a new draft is created in the outbox even if nothing was typed yet (before adding images).
     */
    suspend fun save(createIfNew: Boolean = false): String? {
        autosave?.cancel()
        return persist(createIfNew)
    }

    /** Writes the draft now (also the body of the autosave job, which must not cancel itself). */
    private suspend fun persist(createIfNew: Boolean = false): String? {
        val outcome = withContext(io) { runSave(closed, session, saver, createIfNew) }
        mutableState.update { s ->
            if (s == null) return@update null
            val id = s.itemId ?: saver.itemId
            val status = when {
                outcome == SaveOutcome.FAILED -> SaveStatus.FAILED
                saver.hasUnsaved -> SaveStatus.UNSAVED
                else -> SaveStatus.SAVED
            }
            s.copy(itemId = id, saveStatus = status)
        }
        if (outcome == SaveOutcome.SAVED) onChanged()
        return mutableState.value?.itemId
    }

    /**
     * Ctrl+Enter: saves, then Draft ↔ Ready (SPEC 5.3). With [from] (the Draft | Ready buttons of
     * docs/design/desktop-ui.md section 5) only if the draft is still in that state after the save, so two quick
     * clicks never flip it back.
     */
    fun toggleReady(from: DraftState? = null) {
        scope.launch {
            val id = save() ?: return@launch
            val s = mutableState.value ?: return@launch
            if (s.saveStatus == SaveStatus.FAILED) return@launch
            if (from != null && s.draftState != from) return@launch
            val ready = s.draftState == DraftState.DRAFT
            val ok = withContext(io) {
                try {
                    session.outboxOrNull { store -> if (ready) store.markReady(id) else store.backToDraft(id) } != null
                } catch (expected: OutboxException) {
                    false
                }
            }
            if (ok) {
                mutableState.update { it?.copy(draftState = if (ready) DraftState.READY else DraftState.DRAFT) }
                onChanged()
            }
        }
    }

    /** Shows [attachments] as the images of draft [itemId] if it is open (changed in the outbox, or removed). */
    fun setAttachments(itemId: String, attachments: List<DraftAttachment>) {
        mutableState.update { s -> s?.takeIf { it.itemId == itemId }?.copy(attachments = attachments) }
    }

    /**
     * The lock's save step (SPEC 5.2, 5.5), on the cleanup thread, with the outbox about to close: writes the text on
     * screen (encrypted, as any save), then drops it from this editor. Saved, only the draft's id is handed back, to
     * reopen it after the unlock. Not saved (the outbox refused it or the disk failed), the text is handed back so
     * the next unlock can try again: nothing typed is lost to a lock.
     */
    fun saveForLock(store: OutboxStore): LockSave {
        val state = mutableState.value
        val outcome = try {
            saver.save(store)
            LockSave.Saved(state?.itemId ?: saver.itemId)
        } catch (expected: OutboxException) {
            lockSaveFailed(state, saver)
        } catch (expected: IOException) {
            lockSaveFailed(state, saver)
        }
        mutableState.value = null
        saver.reset(null)
        return outcome
    }

    /**
     * After an unlock: [state], which the last lock could not save, is shown again and saved now. Whatever was open
     * is saved first, and stays if it cannot be. It never overwrites a draft that changed meanwhile (a save step that
     * ended after the next unlock): it then becomes a draft of its own (SPEC 4.4, 5.2).
     */
    suspend fun restoreUnsaved(state: EditorState): Restored {
        if (closed) return Restored.NOT_SAVED
        if (mutableState.value != null) save()
        val openStays = mutableState.value?.saveStatus == SaveStatus.FAILED
        val changed = withContext(io) { changedSince(session, state) }
        val text = if (openStays || changed) state.asCopy() else state
        val saved = if (openStays) {
            withContext(io) { createDraft(session, text) }
        } else {
            saver.reset(text.itemId, text.base)
            saver.onEdited()
            mutableState.value = text.copy(preview = false, saveStatus = SaveStatus.UNSAVED, base = null)
            persist()
            mutableState.value?.saveStatus == SaveStatus.SAVED
        }
        return when {
            !saved -> Restored.NOT_SAVED
            text !== state -> Restored.COPY
            else -> Restored.SAVED
        }
    }

    /** The app locked: no more saves from here; the screen is dropped. */
    fun onLocked() {
        closed = true
        autosave?.cancel()
    }

    companion object {
        /** SPEC 5.2: 2 seconds after the last keystroke. */
        const val AUTOSAVE_DELAY_MS: Long = 2_000L
        private const val SECONDS_PER_MINUTE = 60
    }
}

private enum class SaveOutcome { SAVED, NOTHING, FAILED }

/** One save of the editor's draft into the open outbox; nothing once the editor is [closed] (the app locked). */
private fun runSave(closed: Boolean, session: DesktopSession, saver: DraftSaver, createIfNew: Boolean): SaveOutcome =
    when {
        closed -> SaveOutcome.NOTHING
        else -> try {
            if (session.outboxOrNull { saver.save(it, createIfNew) } == null) SaveOutcome.NOTHING else SaveOutcome.SAVED
        } catch (expected: OutboxException) {
            SaveOutcome.FAILED
        } catch (expected: IOException) {
            SaveOutcome.FAILED
        }
    }

/** The lock could not write [state] (its first save may have given it an id): the text is handed on. */
private fun lockSaveFailed(state: EditorState?, saver: DraftSaver): LockSave =
    if (state == null) {
        LockSave.Saved(null)
    } else {
        LockSave.Unsaved(state.copy(itemId = state.itemId ?: saver.itemId, base = saver.base))
    }

/** What became of text a lock could not save ([EditorViewModel.restoreUnsaved]). */
enum class Restored {
    SAVED,

    /** Saved as a draft of its own: its draft had changed, or another one could not be left. */
    COPY,

    NOT_SAVED,
}

/** Whether the draft of [state] no longer is what it was when the lock could not save [state]. */
private fun changedSince(session: DesktopSession, state: EditorState): Boolean {
    val id = state.itemId
    if (id == null || state.base == null) return false
    val stored = try {
        session.outboxOrNull { it.load(id).content }
    } catch (expected: OutboxException) {
        null // gone or damaged: saving says so, and the text stays in the editor
    }
    return stored != null && stored != state.base
}

private fun EditorState.asCopy() = copy(
    itemId = null,
    draftState = DraftState.DRAFT,
    title = if (title.isBlank()) S.RECOVERED_UNTITLED.text else S.RECOVERED_TITLE.format(title),
    attachments = emptyList(),
    base = null,
)

private fun createDraft(session: DesktopSession, state: EditorState): Boolean = try {
    session.outboxOrNull { it.newDraft(state.content()) } != null
} catch (expected: OutboxException) {
    false
} catch (expected: IOException) {
    false
}

/** What the lock's save step did with the editor's text ([EditorViewModel.saveForLock]). */
sealed interface LockSave {
    /** Written (or nothing to write): only the id of the open draft is kept (null: none), never its content. */
    class Saved(val itemId: String?) : LockSave {
        override fun toString(): String = "Saved(itemId=$itemId)"
    }

    /** Not written: the text stays in RAM until the next unlock saves it. toString holds no content. */
    class Unsaved(val state: EditorState) : LockSave {
        override fun toString(): String = "Unsaved(itemId=${state.itemId})"
    }
}

private fun EditorState.contentDiffers(other: EditorState): Boolean = content() != other.content()

/** Runs [block] with the open outbox; null when the app is locked or the outbox closed meanwhile. */
internal fun <T> DesktopSession.outboxOrNull(block: (OutboxStore) -> T): T? = try {
    withOutbox(block)
} catch (expected: SessionLockedException) {
    null
} catch (expected: OutboxException.Closed) {
    null
}
