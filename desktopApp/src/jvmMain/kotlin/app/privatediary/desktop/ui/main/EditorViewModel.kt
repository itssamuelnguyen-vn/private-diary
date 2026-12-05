package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.Draft
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.ui.ScreenModel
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

    val state: StateFlow<EditorState?> = mutableState.asStateFlow()

    /** The app locked since this editor opened: nothing it gets any more (a file dialog's result) may be used. */
    val isLocked: Boolean get() = closed

    /** Shows [draft] (already loaded by the caller). */
    fun open(draft: Draft) {
        val c = draft.content
        saver.reset(draft.itemId)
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
        )
    }

    /** Ctrl+N: an empty draft for today; it is created in the outbox at its first save. */
    fun startNew() {
        saver.reset(null)
        val offsetMin = zone().rules.getOffset(java.time.Instant.now()).totalSeconds / SECONDS_PER_MINUTE
        mutableState.value = EditorState(
            itemId = null, draftState = DraftState.DRAFT, title = "", body = TextFieldValue(""),
            entryDate = today(), tzOffsetMin = offsetMin, mood = null, favorite = false, tags = emptyList(),
        )
    }

    /** Closes the pane (after a discard). */
    fun clear() {
        autosave?.cancel()
        saver.reset(null)
        mutableState.value = null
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
        val outcome = withContext(io) { runSave(createIfNew) }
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

    /** After attachments changed in the outbox: show them. */
    fun setAttachments(draft: Draft) {
        mutableState.update { s -> s?.takeIf { it.itemId == draft.itemId }?.copy(attachments = draft.attachments) }
    }

    /** The lock's save step (SPEC 5.2, 5.5), on the cleanup thread, with the outbox about to close. */
    fun saveForLock(store: OutboxStore) {
        try {
            saver.save(store)
        } catch (expected: OutboxException) {
            // The outbox refused the draft (invalid or closed): nothing more can be done while locking.
        }
    }

    /** The app locked: no more saves from here; the screen is dropped. */
    fun onLocked() {
        closed = true
        autosave?.cancel()
    }

    private fun runSave(createIfNew: Boolean): SaveOutcome = when {
        closed -> SaveOutcome.NOTHING
        else -> try {
            if (session.outboxOrNull { saver.save(it, createIfNew) } == null) SaveOutcome.NOTHING else SaveOutcome.SAVED
        } catch (expected: OutboxException) {
            SaveOutcome.FAILED
        }
    }

    private enum class SaveOutcome { SAVED, NOTHING, FAILED }

    companion object {
        /** SPEC 5.2: 2 seconds after the last keystroke. */
        const val AUTOSAVE_DELAY_MS: Long = 2_000L
        private const val SECONDS_PER_MINUTE = 60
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
