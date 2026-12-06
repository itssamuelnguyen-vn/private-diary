package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.ui.AppEnvironment
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.desktop.ui.export.ExportViewModel
import app.privatediary.desktop.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withContext

/** The two lists of the navigation column (docs/design/desktop-ui.md section 5). */
enum class OutboxFilter { ALL, READY }

/** The outbox column and what is selected (SPEC 5.2, 5.3). */
data class MainUiState(
    val drafts: List<DraftSummary> = emptyList(),
    val selectedId: String? = null,
    /** The selected draft cannot be read: it can only be discarded (SPEC 5.3). */
    val selectedDamaged: Boolean = false,
    val focusMode: Boolean = false,
    val confirmDiscard: Boolean = false,
) {
    val readyCount: Int get() = drafts.count { it.isReady() }
}

/** A Ready draft that can be exported (not damaged). */
fun DraftSummary.isReady(): Boolean = state == DraftState.READY && !damaged

/** The drafts the list shows for [filter]. */
fun List<DraftSummary>.shownFor(filter: OutboxFilter): List<DraftSummary> =
    if (filter == OutboxFilter.ALL) this else filter { it.isReady() }

/**
 * The main screen (SPEC 5.2): outbox list on the left, editor on the right, export and settings dialogs. Lives from
 * one unlock to the next lock; [onLocked] drops the list and the dialogs at once, the lock's save step
 * ([saveForLock]) then the editor's text, and nothing it held is shown again. After an unlock it opens [reopenId]
 * again (the draft open when the app locked, read back from the outbox), or shows [unsaved], text the last lock could
 * not save, and saves it. [unfinishedDiscards]: drafts whose confirmed discard the last lock could not finish (ids
 * only), tried again now (SPEC 5.3).
 */
class MainViewModel(
    private val env: AppEnvironment,
    vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    reopenId: String? = null,
    unsaved: EditorState? = null,
    unfinishedDiscards: Set<String> = emptySet(),
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = mutableState.asStateFlow()

    val editor = EditorViewModel(env.session, scope, io, env.zone, env.today, ::refresh)
    val attachments = AttachmentsViewModel(env.session, env.images, editor, scope, io)
    val export = ExportViewModel(env.session, env.exporter, scope, io, { editor.save() }, ::titleOf, ::refresh)
    val settings = SettingsViewModel(vault, env.session, env.theme, scope, io)

    /** What the last lock passed on: the draft to open again, or text it could not save. */
    val afterUnlock = AfterUnlock()

    /** Confirmed discards until the outbox has done them (SPEC 5.3). */
    val discards = Discards()

    init {
        if (unfinishedDiscards.isEmpty()) refresh() else discards.retry(unfinishedDiscards)
        when {
            unsaved != null -> afterUnlock.restore(unsaved)
            reopenId != null -> afterUnlock.reopen(reopenId)
        }
    }

    /** The draft open at the last lock, read back from the outbox, or text that lock could not save (SPEC 5.2). */
    inner class AfterUnlock {
        private val mutableRestoreFailed = MutableStateFlow(false)

        /** Text the last lock could not save could not be saved after the unlock either: it stays in the editor. */
        val restoreFailed: StateFlow<Boolean> = mutableRestoreFailed.asStateFlow()

        fun dismiss() {
            mutableRestoreFailed.value = false
        }

        /** Shows [state] (text a lock could not save) in the editor and saves it; see [restoreFailed]. */
        fun restore(state: EditorState) {
            scope.launch {
                val saved = editor.restoreUnsaved(state)
                if (dropped) return@launch
                val id = editor.state.value?.itemId
                attachments.load(id, state.attachments)
                mutableState.update { it.copy(selectedId = id, selectedDamaged = false) }
                mutableRestoreFailed.value = !saved
                refresh()
            }
        }

        /**
         * Opens [itemId] again, read from the outbox; if it is gone (discarded, sent) or its discard is pending,
         * nothing is open.
         */
        fun reopen(itemId: String) {
            if (discards.isPending(itemId)) return
            scope.launch {
                val draft = withContext(io) {
                    try {
                        outbox { it.load(itemId) }
                    } catch (expected: OutboxException) {
                        null
                    }
                }
                // Discarded meanwhile (pending): not opened either.
                if (discards.isPending(itemId)) return@launch
                if (draft == null || dropped || editor.state.value != null) return@launch
                editor.open(draft)
                attachments.load(draft.itemId, draft.attachments)
                mutableState.update { it.copy(selectedId = itemId, selectedDamaged = false) }
            }
        }
    }

    /**
     * Drafts whose discard was confirmed but is not done in the outbox yet (ids only, never content). They are never
     * listed nor opened again. The lock's save step finishes them before the outbox closes ([finishForLock]); what
     * still fails is tried again after the unlock: a confirmed discard is never lost to a lock (SPEC 5.3).
     */
    inner class Discards {
        private val pending: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val mutableFailed = MutableStateFlow(false)

        /** A confirmed discard failed (the disk): the draft is listed again; stays until closed. */
        val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

        fun dismissFailed() {
            mutableFailed.value = false
        }

        /** Whether the discard of [itemId] is confirmed but not done yet: it is then neither listed nor opened. */
        fun isPending(itemId: String): Boolean = itemId in pending

        /** Discards [ids] now, in the background: a confirmed discard, or one a lock could not finish. */
        fun retry(ids: Collection<String>) {
            pending += ids
            val todo = ids.toList()
            mutableState.update { s -> s.copy(drafts = s.drafts.filterNot { it.itemId in todo }) }
            // Locked meanwhile (null): they stay pending, for the lock's save step. Failed: listed again, a notice.
            background({ outbox { store -> todo.filterNot { discardNow(store, it) } } }) { failedIds ->
                if (failedIds != null) {
                    pending -= failedIds.toSet()
                    if (failedIds.isNotEmpty()) mutableFailed.value = true
                }
                refresh()
            }
        }

        /** The discards confirmed and not done yet (ids only). */
        fun pendingIds(): Set<String> = pending.toSet()

        /** The lock's save step, before the outbox closes: the ids it could not discard (kept for the unlock). */
        fun finishForLock(store: OutboxStore): Set<String> =
            pending.toList().filterNot { discardNow(store, it) }.toSet()

        /**
         * True when [itemId] is gone from [store] (discarded now, or already); false when the discard failed, for
         * any reason (the disk, or an error of any other kind): its id is then kept, so the lock's save step always
         * goes on to the editor's text. Errors (`Error`) are not caught.
         */
        private fun discardNow(store: OutboxStore, itemId: String): Boolean {
            val gone = try {
                store.discard(itemId)
                true
            } catch (expected: OutboxException.NotFound) {
                true
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Boundary of the lock's save step (SPEC 5.3): any failure keeps the id for a later try; the editor's
                // text must still be saved after this, so nothing may escape. It is shown as a failed discard.
                false
            }
            if (gone) pending -= itemId
            return gone
        }
    }

    fun refresh() {
        background({ outbox { it.list() } ?: emptyList() }) { all ->
            // Read before a pending discard was done, the list may still hold its draft: never shown.
            val drafts = all.filterNot { discards.isPending(it.itemId) }
            mutableState.update { s ->
                val selected = drafts.firstOrNull { it.itemId == (editor.state.value?.itemId ?: s.selectedId) }
                val selectedId = selected?.itemId ?: s.selectedId.takeIf { editor.state.value != null }
                s.copy(drafts = drafts, selectedId = selectedId)
            }
        }
    }

    /** Ctrl+N: saves the current draft and starts a new one. */
    fun newDraft() {
        scope.launch {
            editor.save()
            editor.startNew()
            attachments.load(null, emptyList())
            mutableState.update { it.copy(selectedId = null, selectedDamaged = false) }
        }
    }

    /** Saves the current draft, then opens [itemId] (or marks it damaged); never a draft whose discard is pending. */
    fun select(itemId: String) {
        if (itemId == editor.state.value?.itemId || discards.isPending(itemId)) return
        scope.launch {
            editor.save()
            val draft = withContext(io) {
                try {
                    outbox { it.load(itemId) }
                } catch (expected: OutboxException.Corrupted) {
                    null
                } catch (expected: OutboxException.NotFound) {
                    null
                }
            }
            if (discards.isPending(itemId)) return@launch
            if (draft == null) {
                editor.clear()
                attachments.load(null, emptyList())
            } else {
                editor.open(draft)
                attachments.load(draft.itemId, draft.attachments)
            }
            mutableState.update { it.copy(selectedId = itemId, selectedDamaged = draft == null) }
        }
    }

    fun requestDiscard() = mutableState.update { it.copy(confirmDiscard = it.selectedId != null) }

    fun cancelDiscard() = mutableState.update { it.copy(confirmDiscard = false) }

    /**
     * After the user confirmed: the selected draft is destroyed (key removed first, SPEC 5.3). The editor lets go of
     * it at once, on this thread, so a lock coming before the outbox is done has no text of it to save and nothing to
     * open again; the discard itself stays pending until the outbox has done it ([Discards]).
     */
    fun confirmDiscard() {
        val id = state.value.selectedId ?: editor.state.value?.itemId
        editor.clear()
        attachments.load(null, emptyList())
        mutableState.update { it.copy(confirmDiscard = false, selectedId = null, selectedDamaged = false) }
        if (id != null) discards.retry(listOf(id))
    }

    /** Runs a keyboard shortcut; true when it was one (SPEC 5.2). */
    fun onShortcut(shortcut: Shortcut): Boolean {
        when (shortcut) {
            Shortcut.NEW_DRAFT -> newDraft()
            Shortcut.SAVE -> scope.launch { editor.save() }
            Shortcut.BOLD -> editor.edit(EditorChange.Bold)
            Shortcut.ITALIC -> editor.edit(EditorChange.Italic)
            Shortcut.TOGGLE_READY -> editor.toggleReady()
            Shortcut.LOCK -> env.session.lock(LockReason.USER)
            Shortcut.FOCUS_MODE -> mutableState.update { it.copy(focusMode = !it.focusMode) }
            Shortcut.EXIT_FOCUS_MODE -> {
                if (!state.value.focusMode) return false
                mutableState.update { it.copy(focusMode = false) }
            }
        }
        return true
    }

    /** The lock's save step (SPEC 5.5): the editor's unsaved text, written before the outbox closes, then dropped. */
    fun saveForLock(store: OutboxStore): LockSave = editor.saveForLock(store)

    /**
     * The app locked (any thread): the list (titles, excerpts, tags), the export and "mark as sent" dialogs and the
     * thumbnails are dropped now (SPEC 5.2); the editor keeps its text only until the lock's save step has run.
     */
    fun onLocked() {
        markDropped()
        editor.onLocked()
        attachments.onLocked()
        export.onLocked()
        mutableState.value = MainUiState()
        afterUnlock.dismiss()
    }

    private fun titleOf(itemId: String): String =
        state.value.drafts.firstOrNull { it.itemId == itemId }?.title.orEmpty()

    private fun <T> outbox(block: (OutboxStore) -> T): T? = try {
        env.session.withOutbox(block)
    } catch (expected: SessionLockedException) {
        null
    } catch (expected: OutboxException.Closed) {
        null
    }
}
