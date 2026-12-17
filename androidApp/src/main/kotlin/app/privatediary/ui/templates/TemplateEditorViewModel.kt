package app.privatediary.ui.templates

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.TemplateStore
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.launchUnlocked
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes one template (SPEC 4.4, 4.15). Treated like an entry: the text is only here and in the encrypted database;
 * saved state holds the id alone; what is typed right before a lock is saved ([AutosaveRegistry]); when this ViewModel
 * goes (on every lock) the text fields are emptied, their undo history too.
 */
class TemplateEditorViewModel(
    initialId: String?,
    private val store: TemplateStore,
    private val registry: AutosaveRegistry,
    savedState: SavedStateHandle,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    resumeUnsaved: Boolean = false,
    /** "Bản khôi phục: ..." for text kept as a template of its own ([TemplateAutosave]). */
    recoveredName: (String) -> String,
) : ViewModel() {
    val name = TextFieldState()
    val body = TextFieldState()

    var loaded by mutableStateOf(false)
        private set

    /** The template could not be read, so there is nothing to edit. */
    var loadFailed by mutableStateOf(false)
        private set

    /** The last save failed; the text is only here (and tried again by itself). */
    var saveFailed by mutableStateOf(false)
        private set

    private var kept = if (resumeUnsaved) registry.waiting.filterIsInstance<TemplateAutosave>().firstOrNull() else null

    /** This text comes from before a lock that could not save it. */
    val fromBeforeLock: Boolean = kept?.unsaved != null

    private val autosave = TemplateAutosave(
        kept?.templateId ?: savedState.get<String>(KEY_TEMPLATE_ID) ?: initialId,
        kept?.newId ?: store.newId(),
        store,
        viewModelScope,
        io,
        recoveredName,
        known = kept?.known,
        onCreated = { savedState[KEY_TEMPLATE_ID] = it },
    )
    private var known: TemplateText? = null

    init {
        registry.register(autosave)
        viewModelScope.launch { autosave.failed.collect { saveFailed = it } }
        // The text went to a new template: the name field shows its name.
        viewModelScope.launch {
            autosave.recovered.collect { moved -> if (moved != null) name.setTextAndPlaceCursorAtEnd(moved) }
        }
        launchUnlocked({ loadFailed = true }) {
            val unsaved = kept?.unsaved
            if (unsaved == null) load() else resume(unsaved)
            known = current
            loaded = true
            snapshotFlow { current }.collect(::noteEdit)
        }
    }

    private suspend fun load() {
        val template = autosave.templateId?.let { id -> withContext(io) { store.get(id) } } ?: return
        val text = TemplateText(template.name, template.body)
        autosave.loaded(text)
        show(text)
    }

    private fun resume(unsaved: TemplateText) {
        show(unsaved)
        autosave.edit(unsaved)
        kept?.let {
            registry.take(it)
            it.discard()
        }
        kept = null
        retrySave()
    }

    private fun show(text: TemplateText) {
        name.setTextAndPlaceCursorAtEnd(text.name)
        body.setTextAndPlaceCursorAtEnd(text.body)
        name.undoState.clearHistory()
        body.undoState.clearHistory()
    }

    private fun noteEdit(text: TemplateText) {
        if (text == known) return
        known = text
        autosave.edit(text)
    }

    fun retrySave() {
        viewModelScope.launch { autosave.trySave() }
    }

    /**
     * Saves, then [onDone]; stays if the save failed, unless the user agreed to [dropUnsaved]. Before the template is
     * read there is nothing to save: the fields are still empty, the template is not (review phase-3d #2).
     */
    fun saveAndLeave(dropUnsaved: Boolean = false, onDone: () -> Unit) {
        if (!loaded) {
            onDone()
            return
        }
        if (dropUnsaved) {
            known = current
            autosave.discard()
            onDone()
            return
        }
        viewModelScope.launch {
            autosave.edit(current)
            if (autosave.trySave()) onDone()
        }
    }

    private val current: TemplateText get() = TemplateText(name.text.toString(), body.text.toString())

    override fun onCleared() {
        if (loaded) noteEdit(current)
        registry.release(autosave)
        name.clearSecret()
        body.clearSecret()
    }

    companion object {
        /** The only key in saved state: an id, never content. */
        const val KEY_TEMPLATE_ID = "template_id"
    }
}
