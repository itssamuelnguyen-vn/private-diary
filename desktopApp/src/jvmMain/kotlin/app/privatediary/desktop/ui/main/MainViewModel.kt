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
 * one unlock to the next lock; after [onLocked] it is dropped and nothing it held is shown again.
 */
class MainViewModel(
    private val env: AppEnvironment,
    vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = mutableState.asStateFlow()

    val editor = EditorViewModel(env.session, scope, io, env.zone, env.today, ::refresh)
    val attachments = AttachmentsViewModel(env.session, env.images, editor, scope, io)
    val export = ExportViewModel(env.session, env.exporter, scope, io, { editor.save() }, ::titleOf, ::refresh)
    val settings = SettingsViewModel(vault, env.session, env.theme, scope, io)

    init {
        refresh()
    }

    fun refresh() {
        background({ outbox { it.list() } ?: emptyList() }) { drafts ->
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

    /** Saves the current draft, then opens [itemId] (or marks it damaged). */
    fun select(itemId: String) {
        if (itemId == editor.state.value?.itemId) return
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

    /** After the user confirmed: the selected draft is destroyed (key removed first, SPEC 5.3). */
    fun confirmDiscard() {
        val id = state.value.selectedId ?: editor.state.value?.itemId
        mutableState.update { it.copy(confirmDiscard = false) }
        if (id == null) {
            editor.clear()
            return
        }
        background({ outbox { it.discard(id) } }) {
            editor.clear()
            attachments.load(null, emptyList())
            mutableState.update { s -> s.copy(selectedId = null, selectedDamaged = false) }
            refresh()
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

    /** The lock's save step (SPEC 5.5): the editor's unsaved text, written before the outbox closes. */
    fun saveForLock(store: OutboxStore) = editor.saveForLock(store)

    fun onLocked() = editor.onLocked()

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
