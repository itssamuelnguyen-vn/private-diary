package app.privatediary.ui.editor

import android.database.SQLException
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.TemplateStore
import app.privatediary.data.db.TagEntity
import app.privatediary.data.toDraft
import app.privatediary.data.wordCount
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.PhotoActions
import app.privatediary.ui.components.clearSecret
import app.privatediary.shared.container.TagNames
import app.privatediary.ui.components.launchUnlocked
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether [name] is too long for a new tag (SPEC 4.10). One of these tags from before the limit can still be used: it
 * is found with [TagNames.key], the comparison of the repository, so that the two never disagree.
 */
internal fun List<TagEntity>.refuse(name: String): Boolean = when {
    !TagNames.tooLong(name) -> false
    TagNames.tooLongToCompare(name.trim()) -> true
    else -> TagNames.key(name).let { key -> none { TagNames.key(it.name) == key } }
}

/**
 * The editor (SPEC 4.4). The database is the source of truth: only the entry id goes into [SavedStateHandle]
 * ([KEY_ENTRY_ID]); the title and body live in [TextFieldState]s held here (never `rememberSaveable`), loaded from
 * the store and autosaved 2 s after the last change through [EntryAutosave], which the lock flushes before the database
 * closes (SPEC 6.6). A new entry is created at its first text: leaving an untouched new entry leaves nothing.
 * The photos are in [photos] (phase 3a); the entry is created before its first photo.
 *
 * Text that cannot be saved stays: [saveFailed] tells the screen, and a lock hands it to [registry], which keeps it
 * until the next unlock. With [resumeUnsaved] this editor shows that text again (SPEC 4.4).
 */
class EditorViewModel(
    initialId: String?,
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val registry: AutosaveRegistry,
    savedState: SavedStateHandle,
    photoActions: PhotoActions,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** The day a new entry is about; today unless it was started from a day of the calendar. */
    initialDate: LocalDate? = null,
    resumeUnsaved: Boolean = false,
    /** The title of the entry that keeps text whose own entry was changed meanwhile, from the title of that one. */
    private val recoveredTitle: (String) -> String,
    /** Only used for a new entry. */
    templateStore: TemplateStore? = null,
) : ViewModel() {
    val title = TextFieldState()
    val body = TextFieldState()

    var loaded by mutableStateOf(false)
        private set
    var date: LocalDate by mutableStateOf(initialDate ?: LocalDate.now())
        private set
    var mood: Int? by mutableStateOf(null)
        private set
    var favorite by mutableStateOf(false)
        private set
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set
    var allTags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    val wordCount: Int get() = wordCount(title.text.toString()) + wordCount(body.text.toString())

    /** What the last lock could not save, if this editor is to show it again; let go of once [autosave] has it. */
    private var kept = if (resumeUnsaved) registry.waiting.filterIsInstance<EntryAutosave>().firstOrNull() else null

    private val autosave = EntryAutosave(
        // Text from before a lock goes on where it was: the same entry, also one that was only about to be created.
        kept?.target ?: (savedState.get<String>(KEY_ENTRY_ID) ?: initialId)?.let { EntryTarget(it, exists = true) }
            ?: EntryTarget(entries.newId(), exists = false),
        entries,
        viewModelScope,
        io,
        Recovery(recoveredTitle, registry::noteRecovered),
        onCreated = { savedState[KEY_ENTRY_ID] = it },
    )

    /** What [autosave] knows of: the text as loaded or as last given to it. */
    private var known: EditorSnapshot? = null

    /** The last save failed; the text is only here (and tried again by itself). */
    var saveFailed by mutableStateOf(false)
        private set

    /** The entry could not be read, so there is nothing to edit. */
    var loadFailed by mutableStateOf(false)
        private set

    /** The last change of a tag failed; the text is not touched by it. */
    var tagFailed by mutableStateOf(false)
        private set

    /** This text comes from before a lock that could not save it. */
    val fromBeforeLock: Boolean = kept?.unsaved != null

    /** The photos of the entry (SPEC 4.4). */
    val photos = EditorPhotos(viewModelScope, photoActions, io) { autosave.ensureEntry(current, force = true) }

    /** What a new entry can start from (SPEC 4.4); nothing for one that already existed. */
    val templates = EditorTemplates(viewModelScope, templateStore.takeIf { initialId == null }, io)

    init {
        registry.register(autosave)
        templates.load()
        viewModelScope.launch { autosave.failed.collect { saveFailed = it } }
        launchUnlocked({ tagFailed = true }) {
            // The text is another entry now, with a title of its own; its old one had changed. What was typed in the
            // title while it was written is kept.
            autosave.moved.filterNotNull().collect { moved ->
                val shown = title.text.toString()
                title.setTextAndPlaceCursorAtEnd(if (shown == moved.typed) moved.title else recoveredTitle(shown))
                autosave.entryId?.let { id ->
                    tags = withContext(io) { tagStore.tagsOf(id) }
                    photos.load(id) // the photos stay with the old entry, and must not be removed from here
                }
            }
        }
        launchUnlocked({ loadFailed = true }) {
            val unsaved = kept?.unsaved
            if (unsaved == null) load() else resume(unsaved)
            known = current
            loaded = true
            snapshotFlow { current }.collect(::noteEdit)
        }
    }

    private fun noteEdit(snapshot: EditorSnapshot) {
        if (snapshot == known) return
        known = snapshot
        autosave.edit(snapshot)
    }

    /** Shows [unsaved] and tries to save it at once; the database is only asked for the tags and photos. */
    private suspend fun resume(unsaved: EditorSnapshot) {
        title.setTextAndPlaceCursorAtEnd(unsaved.title)
        body.setTextAndPlaceCursorAtEnd(unsaved.body)
        date = unsaved.date
        mood = unsaved.mood
        favorite = unsaved.favorite
        autosave.edit(unsaved)
        kept?.let {
            registry.take(it)
            it.discard()
        }
        kept = null
        viewModelScope.launch { autosave.trySave() }
        try {
            allTags = withContext(io) { tagStore.all() }
            autosave.entryId?.let { id ->
                photos.load(id)
                tags = withContext(io) { tagStore.tagsOf(id) }
            }
        } catch (expected: SQLException) {
            // The same trouble that keeps the text from being saved: the text matters more than its tags.
        }
    }

    private suspend fun load() {
        val id = autosave.entryId
        allTags = withContext(io) { tagStore.all() }
        if (id == null) return
        val entry = withContext(io) { entries.get(id) } ?: return
        autosave.loaded(entry.toDraft())
        title.setTextAndPlaceCursorAtEnd(entry.title)
        body.setTextAndPlaceCursorAtEnd(entry.body)
        // Loading is not an edit the user can undo.
        title.undoState.clearHistory()
        body.undoState.clearHistory()
        date = LocalDate.parse(entry.entryDate)
        mood = entry.mood
        favorite = entry.isFavorite
        tags = withContext(io) { tagStore.tagsOf(id) }
        photos.load(id)
    }

    fun changeDate(value: LocalDate) {
        date = value
    }

    fun changeMood(value: Int?) {
        mood = value
    }

    fun toggleFavorite() {
        favorite = !favorite
    }

    /** Adds a tag by name (existing one, ignoring case, or a new one). The entry is created if needed. */
    fun addTag(name: String) {
        if (name.isBlank() || allTags.refuse(name)) return
        tagFailed = false
        launchUnlocked({ tagFailed = true }) {
            val id = autosave.ensureEntry(current, force = true) ?: return@launchUnlocked
            val tag = withContext(io) { tagStore.getOrCreate(name) }
            withContext(io) { tagStore.attach(id, tag.id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
            allTags = withContext(io) { tagStore.all() }
        }
    }

    fun removeTag(tag: TagEntity) {
        val id = autosave.entryId ?: return
        tagFailed = false
        launchUnlocked({ tagFailed = true }) {
            withContext(io) { tagStore.detach(id, tag.id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
        }
    }

    /**
     * Back / swipe back / done: save now, then [onDone] (SPEC 1.5, 4.4). Stays if the save failed ([saveFailed]); with
     * [dropUnsaved], which the user agreed to, leaves without what could not be saved. Before the entry is read there
     * is nothing to save: the fields are still empty, the entry is not (review phase-3d #3).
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

    /** "Try again" after [saveFailed]. */
    fun retrySave() {
        viewModelScope.launch { autosave.trySave() }
    }

    private val current: EditorSnapshot
        get() = EditorSnapshot(title.text.toString(), body.text.toString(), date, mood, favorite)

    override fun onCleared() {
        // The last keys may not have reached the collector yet.
        if (loaded) noteEdit(current)
        registry.release(autosave)
        templates.clear()
        // What is not saved yet is in [autosave] now, without the undo history.
        title.clearSecret()
        body.clearSecret()
    }

    companion object {
        /** The only editor key in saved state: an id, never content. */
        const val KEY_ENTRY_ID = "entry_id"
    }
}
