package app.privatediary.ui.editor

import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.domain.Autosaver
import app.privatediary.domain.UnsavedWork
import java.time.LocalDate
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What is autosaved: the text and the fields of the entry (tags are saved at once, they need no debounce). */
internal data class EditorSnapshot(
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
 * Saves the entry of one editor (SPEC 4.4): creates it at its first text, then updates it. Knows nothing of the
 * ViewModel, so it can outlive it until the lock has saved what was typed last (`AutosaveRegistry.release`) without
 * keeping the screen, its text fields and their undo history in RAM.
 */
internal class EntryAutosave(
    entryId: String?,
    private val entries: EntryStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val onCreated: (String) -> Unit,
) : UnsavedWork {
    /** The entry, once it exists. */
    @Volatile
    var entryId: String? = entryId
        private set

    private val createMutex = Mutex()
    private val saver = Autosaver<EditorSnapshot>(scope, io) { save(it) }

    val failed: StateFlow<Boolean> get() = saver.failed
    val unsaved: EditorSnapshot? get() = saver.unsaved
    override val hasUnsaved: Boolean get() = saver.hasUnsaved

    fun edit(snapshot: EditorSnapshot) = saver.edit(snapshot)

    override suspend fun flush() = saver.flush()

    suspend fun trySave(): Boolean = saver.trySave()

    override fun discard() = saver.discard()

    private suspend fun save(snapshot: EditorSnapshot) {
        val id = ensureEntry(snapshot) ?: return
        val s = snapshot
        withContext(io) { entries.save(EntryDraft(id, s.date.toString(), s.title, s.body, s.mood, s.favorite)) }
    }

    /**
     * The entry id, creating the entry if this is a new one with some content (null: still nothing to save).
     *
     * While the editor is open a creation that has begun is finished even if the editor goes meanwhile: cancelled
     * between the insert and its id, the text would be saved a second time as another entry. The lock's own flush runs
     * after the editor is gone and stays bounded by its time limit (SPEC 6.6).
     */
    suspend fun ensureEntry(snapshot: EditorSnapshot, force: Boolean = false): String? = createMutex.withLock {
        entryId?.let { return it }
        if (!force && snapshot.blank) return null
        val finish = if (scope.isActive) NonCancellable else EmptyCoroutineContext
        withContext(finish) { create(snapshot) }
    }

    private suspend fun create(snapshot: EditorSnapshot): String {
        val created = withContext(io) {
            entries.create(
                title = snapshot.title,
                body = snapshot.body,
                entryDate = snapshot.date,
                mood = snapshot.mood,
                isFavorite = snapshot.favorite,
            )
        }
        entryId = created.id
        onCreated(created.id)
        return created.id
    }

    override fun toString() = "EntryAutosave(***)"
}
