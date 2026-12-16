package app.privatediary.ui.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.db.TagEntity
import app.privatediary.data.wordCount
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.Autosaver
import app.privatediary.domain.PhotoActions
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What is autosaved: the text and the fields of the entry (tags are saved at once, they need no debounce). */
private data class EditorSnapshot(
    val title: String,
    val body: String,
    val date: LocalDate,
    val mood: Int?,
    val favorite: Boolean,
) {
    val blank: Boolean get() = title.isBlank() && body.isBlank()

    override fun toString() = "EditorSnapshot"
}

/**
 * The editor (SPEC 4.4). The database is the source of truth: only the entry id goes into [SavedStateHandle]
 * ([KEY_ENTRY_ID]); the title and body live in [TextFieldState]s held here (never `rememberSaveable`), loaded from
 * the store and autosaved 2 s after the last change through [Autosaver], which the lock flushes before the database
 * closes (SPEC 6.6). A new entry is created at its first text: leaving an untouched new entry leaves nothing.
 * The photos are in [photos] (phase 3a); the entry is created before its first photo.
 */
class EditorViewModel(
    initialId: String?,
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val registry: AutosaveRegistry,
    private val savedState: SavedStateHandle,
    photoActions: PhotoActions,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** The day a new entry is about; today unless it was started from a day of the calendar. */
    initialDate: LocalDate? = null,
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

    private var entryId: String? = savedState.get<String>(KEY_ENTRY_ID) ?: initialId
    private val createMutex = Mutex()
    private val saver = Autosaver<EditorSnapshot>(viewModelScope, io) { save(it) }

    /** The photos of the entry (SPEC 4.4). */
    val photos = EditorPhotos(viewModelScope, photoActions, io) { ensureEntry(current, force = true) }

    init {
        registry.register(saver)
        viewModelScope.launch {
            load()
            loaded = true
            snapshotFlow { EditorSnapshot(title.text.toString(), body.text.toString(), date, mood, favorite) }
                .drop(1)
                .collect { saver.edit(it) }
        }
    }

    private suspend fun load() {
        val id = entryId
        allTags = withContext(io) { tagStore.all() }
        if (id == null) return
        val entry = withContext(io) { entries.get(id) } ?: return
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

    private suspend fun save(snapshot: EditorSnapshot) {
        val id = ensureEntry(snapshot) ?: return
        val s = snapshot
        withContext(io) { entries.save(EntryDraft(id, s.date.toString(), s.title, s.body, s.mood, s.favorite)) }
    }

    /** The entry id, creating the entry if this is a new one with some content (null: still nothing to save). */
    private suspend fun ensureEntry(snapshot: EditorSnapshot?, force: Boolean = false): String? = createMutex.withLock {
        entryId?.let { return it }
        if (!force && (snapshot == null || snapshot.blank)) return null
        val created = withContext(io) {
            entries.create(
                title = snapshot?.title.orEmpty(),
                body = snapshot?.body.orEmpty(),
                entryDate = snapshot?.date ?: date,
                mood = snapshot?.mood ?: mood,
                isFavorite = snapshot?.favorite ?: favorite,
            )
        }
        entryId = created.id
        savedState[KEY_ENTRY_ID] = created.id
        created.id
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
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = ensureEntry(current, force = true) ?: return@launch
            val tag = withContext(io) { tagStore.getOrCreate(name) }
            withContext(io) { tagStore.attach(id, tag.id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
            allTags = withContext(io) { tagStore.all() }
        }
    }

    fun removeTag(tag: TagEntity) {
        val id = entryId ?: return
        viewModelScope.launch {
            withContext(io) { tagStore.detach(id, tag.id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
        }
    }

    /** Back / swipe back / done: save now, then [onDone] (SPEC 1.5, 4.4). */
    fun saveAndLeave(onDone: () -> Unit) {
        viewModelScope.launch {
            saver.edit(current)
            saver.flush()
            onDone()
        }
    }

    private val current: EditorSnapshot
        get() = EditorSnapshot(title.text.toString(), body.text.toString(), date, mood, favorite)

    override fun onCleared() {
        registry.unregister(saver)
    }

    /** onCleared for the JVM tests. */
    internal fun clearForTest() = onCleared()

    companion object {
        /** The only editor key in saved state: an id, never content. */
        const val KEY_ENTRY_ID = "entry_id"
    }
}
