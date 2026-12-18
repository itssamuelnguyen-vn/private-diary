package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.Draft
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.security.SessionState
import app.privatediary.desktop.ui.AppEnvironment
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.desktop.ui.export.ExportViewModel
import app.privatediary.desktop.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    unfinishedDiscards: Set<PendingDestroy> = emptySet(),
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = mutableState.asStateFlow()

    val editor = EditorViewModel(env.session, scope, io, env.zone, env.today, ::refresh)
    val attachments = AttachmentsViewModel(
        env.session, env.images, editor, scope, io, { discards.retry(listOf(it)) }, { discards.visible(it) },
    )
    val export = ExportViewModel(
        env.session, env.exporter, scope, io, { editor.save() }, ::titleOf, ::refresh, { discards.markSent(it) },
    )
    val settings = SettingsViewModel(vault, env.session, env.theme, scope, io, env.language, env.clock)

    /** What the last lock passed on: the draft to open again, or text it could not save. */
    val afterUnlock = AfterUnlock()

    /** Confirmed discards until the outbox has done them (SPEC 5.3). */
    val discards = Discards()

    /** Whether the open draft can be left without losing text (SPEC 5.2). */
    val leaving = Leaving()

    private val opening = Opening(scope)

    init {
        if (unfinishedDiscards.isEmpty()) refresh() else discards.retry(unfinishedDiscards)
        when {
            unsaved != null -> afterUnlock.restore(unsaved)
            reopenId != null -> afterUnlock.reopen(reopenId)
        }
    }

    /** A draft that cannot be saved is not left: what was typed exists on the screen only. */
    inner class Leaving {
        private val mutableKept = MutableStateFlow(false)

        /** The open draft was kept on the screen because it could not be saved. */
        val kept: StateFlow<Boolean> = mutableKept.asStateFlow()

        fun dismiss() {
            mutableKept.value = false
        }

        /**
         * Saves the open draft; false, and [kept] says so, when that failed. False too once the app locked meanwhile:
         * its text then belongs to the lock's save step, which must still find it in the editor.
         */
        suspend fun saved(): Boolean {
            var tries = 0
            do {
                editor.save()
                val status = editor.state.value?.saveStatus
                // Typed on while it was being saved: once more.
            } while (status == SaveStatus.UNSAVED && !locked() && ++tries < MAX_SAVES)
            val status = editor.state.value?.saveStatus
            mutableKept.value = status == SaveStatus.FAILED && !locked()
            return !locked() && (status == null || status == SaveStatus.SAVED)
        }

        /** The session locks a moment before this screen is dropped; a save in between writes nothing. */
        private fun locked() = dropped || env.session.state.value == SessionState.LOCKED
    }

    /** The draft open at the last lock, read back from the outbox, or text that lock could not save (SPEC 5.2). */
    inner class AfterUnlock {
        private val mutableRestoreFailed = MutableStateFlow(false)

        /** Text the last lock could not save could not be saved after the unlock either: it stays in the editor. */
        val restoreFailed: StateFlow<Boolean> = mutableRestoreFailed.asStateFlow()

        private val mutableRecovered = MutableStateFlow(false)

        /** It was saved as a draft of its own, because its draft had changed (SPEC 5.2): told once. */
        val recovered: StateFlow<Boolean> = mutableRecovered.asStateFlow()

        fun dismiss() {
            mutableRestoreFailed.value = false
            mutableRecovered.value = false
            mutableLateFailed.value = false
        }

        private val mutableLateFailed = MutableStateFlow(false)

        /** Text that came late still cannot be written: it waits in RAM for the next lock ([LateText]). */
        val lateFailed: StateFlow<Boolean> = mutableLateFailed.asStateFlow()

        /**
         * Shows [state] (text a lock could not save) in the editor and saves it; see [restoreFailed]. Not dispatched:
         * it is in the editor when this returns, where a lock coming at once finds it.
         */
        fun restore(state: EditorState) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val restored = editor.restoreUnsaved(state)
                if (dropped) return@launch
                val shown = editor.state.value
                attachments.load(shown?.itemId, shown?.attachments.orEmpty())
                mutableState.update { it.copy(selectedId = shown?.itemId, selectedDamaged = false) }
                mutableRestoreFailed.value = restored == null
                if (restored == Restored.COPY) tellRecovered()
                refresh()
            }
        }

        /** Text of a lock became a draft of its own (now, or in the lock's save step). */
        fun tellRecovered() {
            mutableRecovered.value = true
        }

        /** The same from an older lock, which ended after the next unlock (any thread): the editor is left alone. */
        fun restoreLate(states: List<EditorState>) {
            states.forEach(editor.late::hold)
            background({ writeLate() }) { restored ->
                if (restored == Restored.COPY) tellRecovered()
                mutableLateFailed.value = editor.late.isHeld
                refresh()
            }
        }

        /** Not once this screen was dropped: its late text has then gone on to the next one. */
        private fun writeLate(): Restored? = outbox { store ->
            if (dropped) null else editor.late.write(store) { it == editor.state.value?.itemId || it == opening.itemId }
        }

        /**
         * Opens [itemId] again, read from the outbox; if it is gone (discarded, sent) or its discard is pending,
         * nothing is open.
         */
        fun reopen(itemId: String) {
            if (discards.isPending(itemId)) return
            opening.launch(itemId) {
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
                val shown = discards.visible(draft)
                editor.open(shown)
                attachments.load(shown.itemId, shown.attachments)
                mutableState.update { it.copy(selectedId = itemId, selectedDamaged = false) }
            }
        }
    }

    /**
     * Destructions the user confirmed and the outbox has not done yet ([PendingDestroy]: ids, a revision, a package
     * path; never content): a discarded draft, the drafts and package of a "mark as sent", a removed image. Their
     * drafts are never listed nor opened again, their images never shown again. The lock's save step finishes them
     * before the outbox closes ([finishForLock]); what still fails is tried again after the unlock: a confirmed
     * destruction is never lost to a lock (SPEC 5.2, 5.3, 5.4).
     */
    inner class Discards {
        private val pending: MutableSet<PendingDestroy> = ConcurrentHashMap.newKeySet()
        private val mutableFailed = MutableStateFlow(false)
        private val mutablePackageFailed = MutableStateFlow(false)
        private val mutableImageFailed = MutableStateFlow(false)

        /** A confirmed discard failed (the disk): the draft is listed again; stays until closed. */
        val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

        /** The exported package of a "mark as sent" could not be deleted; stays until closed. */
        val packageFailed: StateFlow<Boolean> = mutablePackageFailed.asStateFlow()

        fun dismissFailed() {
            mutableFailed.value = false
        }

        /** An image the user removed could not be removed (the disk): it is shown again; stays until closed. */
        val imageFailed: StateFlow<Boolean> = mutableImageFailed.asStateFlow()

        fun dismissPackageFailed() {
            mutablePackageFailed.value = false
        }

        fun dismissImageFailed() {
            mutableImageFailed.value = false
        }

        /** [draft] without the images whose removal is pending: they are never shown again (SPEC 5.2). */
        fun visible(draft: Draft): Draft {
            val gone = pending.filterIsInstance<PendingDestroy.Attachment>()
                .filter { it.itemId == draft.itemId }.map { it.attachmentId }.toSet()
            if (gone.isEmpty()) return draft
            return Draft(
                draft.itemId, draft.state, draft.createdAt, draft.updatedAt, draft.revision, draft.content,
                draft.attachments.filterNot { it.id in gone },
            )
        }

        /** Whether a destruction of [itemId] is confirmed but not done yet: it is then neither listed nor opened. */
        fun isPending(itemId: String): Boolean = pending.any { it is PendingDestroy.Draft && it.itemId == itemId }

        /** Does [steps] now, in the background: a confirmed discard or "mark as sent", or what a lock left. */
        fun retry(steps: Collection<PendingDestroy>) {
            pending += steps
            val todo = steps.toList()
            val ids = todo.filterIsInstance<PendingDestroy.Draft>().map { it.itemId }.toSet()
            mutableState.update { s -> s.copy(drafts = s.drafts.filterNot { it.itemId in ids }) }
            // Locked meanwhile (null): they stay pending, for the lock's save step. Failed: listed again, a notice.
            background({ outbox { store -> todo.filterNot { carryOut(store, it) } } }) { failedSteps ->
                if (failedSteps != null) {
                    // A package not deleted stays pending (review 7e-D fixes, 150-1): tried again at the next lock,
                    // named in the notice and in the question when closing, until the file is gone.
                    pending -= failedSteps.filterNot { it is PendingDestroy.Package }.toSet()
                    if (failedSteps.any { it is PendingDestroy.Draft }) mutableFailed.value = true
                    if (failedSteps.any { it is PendingDestroy.Package }) mutablePackageFailed.value = true
                    showImagesAgain(failedSteps.filterIsInstance<PendingDestroy.Attachment>())
                }
                refresh()
            }
        }

        /**
         * "Mark as sent" was confirmed ([steps] from `OutboxExporter.claimMarkSent`): done like a discard (SPEC 5.4).
         * The draft open in the editor is kept when it has text not saved yet (it changed since the export, so it
         * would be kept anyway); otherwise, if it is to go, the editor lets go of it at once.
         */
        fun markSent(steps: List<PendingDestroy>) {
            val open = editor.state.value
            val changed = open?.itemId?.takeIf { open.saveStatus != SaveStatus.SAVED }
            val todo = steps.filterNot { it is PendingDestroy.Draft && it.itemId == changed }
            if (open?.itemId != null && todo.any { it is PendingDestroy.Draft && it.itemId == open.itemId }) {
                editor.clear()
                attachments.load(null, emptyList())
                mutableState.update { it.copy(selectedId = null, selectedDamaged = false) }
            }
            if (todo.isNotEmpty()) retry(todo)
        }

        /** Images whose removal failed are in the draft still: the editor shows them again, with a notice. */
        private fun showImagesAgain(failed: List<PendingDestroy.Attachment>) {
            if (failed.isEmpty()) return
            mutableImageFailed.value = true
            val itemId = editor.state.value?.itemId?.takeIf { id -> failed.any { it.itemId == id } } ?: return
            background({
                try {
                    outbox { it.load(itemId) }
                } catch (expected: OutboxException) {
                    null
                }
            }) { draft ->
                if (draft == null || editor.state.value?.itemId != itemId) return@background
                val shown = visible(draft)
                editor.setAttachments(itemId, shown.attachments)
                attachments.load(itemId, shown.attachments)
            }
        }

        /** The destructions confirmed and not done yet. */
        fun pendingSteps(): Set<PendingDestroy> = pending.toSet()

        /** Exported packages still to delete: shown with their path, so the user can delete them by hand. */
        val packagesToDelete: List<java.nio.file.Path>
            get() = pending.filterIsInstance<PendingDestroy.Package>().map { it.file }

        /** The lock's save step, before the outbox closes: what it could not do (kept for the unlock). */
        fun finishForLock(store: OutboxStore): Set<PendingDestroy> =
            pending.toList().filterNot { carryOut(store, it) }.toSet()

        /**
         * True when [step] is done in [store] (now, or already); false when it failed, for any reason (the disk, a
         * file in use, an error of any other kind): it is then kept, so the lock's save step always goes on to the
         * editor's text. Errors (`Error`) are not caught.
         */
        private fun carryOut(store: OutboxStore, step: PendingDestroy): Boolean {
            val done = try {
                step.carryOut(store)
                true
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Boundary of the lock's save step (SPEC 5.3): any failure keeps the step for a later try; the
                // editor's text must still be saved after this, so nothing may escape. It is shown as a failure.
                false
            }
            if (done) pending -= step
            return done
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

    /** Ctrl+N: saves the current draft and starts a new one; stays when it cannot be saved ([Leaving]). */
    fun newDraft() {
        scope.launch {
            if (!leaving.saved()) return@launch
            editor.startNew()
            attachments.load(null, emptyList())
            mutableState.update { it.copy(selectedId = null, selectedDamaged = false) }
        }
    }

    /**
     * Saves the current draft, then opens [itemId] (or marks it damaged); never a draft whose discard is pending. Stays
     * when the current one cannot be saved ([Leaving]).
     */
    fun select(itemId: String) {
        if (itemId == editor.state.value?.itemId || discards.isPending(itemId)) return
        opening.launch(itemId) {
            if (!leaving.saved()) return@launch
            val draft = withContext(io) {
                try {
                    outbox { it.load(itemId) }
                } catch (expected: OutboxException.Corrupted) {
                    null
                } catch (expected: OutboxException.NotFound) {
                    null
                }
            }
            // Saved once more: the user may have typed while it was loading.
            if (dropped || discards.isPending(itemId) || !leaving.saved()) return@launch
            if (draft == null) {
                editor.clear()
                attachments.load(null, emptyList())
            } else {
                val shown = discards.visible(draft)
                editor.open(shown)
                attachments.load(shown.itemId, shown.attachments)
            }
            mutableState.update { it.copy(selectedId = itemId, selectedDamaged = draft == null) }
        }
    }

    fun requestDiscard() = mutableState.update { 
        // Also a new draft that was never saved: when it cannot be, this is the way out of it.
        it.copy(confirmDiscard = it.selectedId != null || editor.state.value != null)
    }

    fun cancelDiscard() = mutableState.update { it.copy(confirmDiscard = false) }

    /**
     * After the user confirmed: the selected draft is destroyed (key removed first, SPEC 5.3). The editor lets go of
     * it at once, on this thread, so a lock coming before the outbox is done has no text of it to save and nothing to
     * open again; the discard itself stays pending until the outbox has done it ([Discards]).
     */
    fun confirmDiscard() {
        val shown = state.value.selectedId ?: editor.state.value?.itemId
        val id = editor.clear().let { shown ?: it }
        attachments.load(null, emptyList())
        mutableState.update { it.copy(confirmDiscard = false, selectedId = null, selectedDamaged = false) }
        if (id != null) {
            editor.late.discard(id)
            discards.retry(listOf(PendingDestroy.Draft(id)))
        }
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
        leaving.dismiss()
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

/** A user who never stops typing is not waited for without end. */
private const val MAX_SAVES = 20

/** The draft being read for the editor ([itemId]): late text is not written into it behind the editor's back. */
private class Opening(private val scope: CoroutineScope) {
    @Volatile
    var itemId: String? = null
        private set

    /** Runs [block], which reads draft [id] and shows it. */
    fun launch(id: String, block: suspend () -> Unit) {
        itemId = id
        scope.launch {
            try {
                block()
            } finally {
                if (itemId == id) itemId = null
            }
        }
    }
}
