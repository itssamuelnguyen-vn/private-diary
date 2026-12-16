package app.privatediary.ui.editor

import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.data.KnownEntry
import app.privatediary.data.SaveResult
import app.privatediary.data.wellFormed
import app.privatediary.domain.Autosaver
import app.privatediary.domain.UnsavedWork
import java.time.LocalDate
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * The row an editor writes to. A new entry has its [id] from the beginning, before it [exists], so every save, also one
 * the lock cut short, goes to the same entry (review phase-3e-1 #10).
 */
internal data class EntryTarget(
    val id: String,
    val exists: Boolean,
    val known: KnownEntry = KnownEntry(null),
    /** The title of the entry that was changed, while its text waits to be written as this new one. */
    val recovering: String? = null,
) {
    override fun toString() = "EntryTarget(id=$id, exists=$exists)"
}

/** Text went to a new entry called [title], made from the title [typed] in the editor. */
internal class Moved(val typed: String, val title: String)

/** What to do with text whose entry was changed by something else meanwhile (SPEC 4.4). */
internal class Recovery(
    /** The title of the new entry, from the title of the old one (blank: it had none). */
    val titleOf: (String) -> String,
    /** It was kept as an entry of its own: the user is told once. */
    val onRecovered: () -> Unit,
)

/**
 * Saves the entry of one editor (SPEC 4.4): creates it at its first text, then updates it. Knows nothing of the
 * ViewModel, so it can outlive it until the lock has saved what was typed last (`AutosaveRegistry.release`) without
 * keeping the screen, its text fields and their undo history in RAM.
 *
 * It never overwrites what something else wrote (review phase-3e-1 #11): when the entry is no longer as this editor
 * left it, the text becomes a new entry of the same day ([Recovery]), and the editor goes on with that one ([moved]).
 */
internal class EntryAutosave(
    target: EntryTarget,
    private val entries: EntryStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val recovery: Recovery,
    private val onCreated: (String) -> Unit,
) : UnsavedWork {
    /** Changed only under [writing], except by [loaded]. */
    @Volatile
    var target: EntryTarget = target
        private set

    /** The entry, once it exists. */
    val entryId: String? get() = target.id.takeIf { target.exists }

    private val mutableMoved = MutableStateFlow<Moved?>(null)

    /** The new entry the text went to, after the old one was changed by something else. */
    val moved: StateFlow<Moved?> = mutableMoved.asStateFlow()

    private val writing = Mutex()
    private val saver = Autosaver<EditorSnapshot>(scope, io) { save(it) }

    val failed: StateFlow<Boolean> get() = saver.failed
    val unsaved: EditorSnapshot? get() = saver.unsaved
    override val hasUnsaved: Boolean get() = saver.hasUnsaved

    /** The row holds [content], as the editor shows it: what is written from now on is a change of it. */
    fun loaded(content: EntryDraft) {
        target = EntryTarget(target.id, exists = true, KnownEntry(content))
    }

    fun edit(snapshot: EditorSnapshot) = saver.edit(snapshot)

    override suspend fun flush() = saver.flush()

    suspend fun trySave(): Boolean = saver.trySave()

    override fun discard() = saver.discard()

    private suspend fun save(snapshot: EditorSnapshot) = writing.withLock {
        if (target.exists || !snapshot.blank) write(snapshot)
    }

    /** The entry id, creating the entry if this is a new one with some content (null: still nothing to save). */
    suspend fun ensureEntry(snapshot: EditorSnapshot, force: Boolean = false): String? = writing.withLock {
        if (!target.exists && (force || !snapshot.blank)) write(snapshot)
        entryId
    }

    /**
     * While the editor is open a write that has begun is finished, even if the editor goes meanwhile. The lock's own
     * flush runs after the editor is gone and stays bounded by its time limit (SPEC 6.6): what it wrote without hearing
     * of it is remembered in [KnownEntry.unsure].
     */
    private suspend fun write(snapshot: EditorSnapshot) =
        withContext(if (scope.isActive) NonCancellable else EmptyCoroutineContext) {
            var result = put(snapshot)
            while (result is SaveResult.Changed) {
                target = EntryTarget(entries.newId(), exists = false, recovering = result.title)
                result = put(snapshot)
            }
        }

    private suspend fun put(s: EditorSnapshot): SaveResult {
        // The title typed here first: it may be what was not saved.
        val title = target.recovering?.let { old -> recovery.titleOf(s.title.ifBlank { old }) } ?: s.title
        val day = s.date.toString()
        // As the database will give it back: otherwise the next save would take it for someone else's change.
        val draft = EntryDraft(target.id, day, title.wellFormed(), s.body.wellFormed(), s.mood, s.favorite)
        val result = try {
            withContext(io) { entries.save(draft, target.known) }
        } catch (e: CancellationException) {
            target = target.copy(known = target.known.copy(unsure = target.known.unsure + draft))
            throw e
        }
        if (result == SaveResult.Saved) written(draft, s.title)
        return result
    }

    private fun written(draft: EntryDraft, typedTitle: String) {
        val before = target
        loaded(draft)
        if (!before.exists) onCreated(draft.id)
        if (before.recovering != null) {
            mutableMoved.value = Moved(typedTitle, draft.title)
            recovery.onRecovered()
        }
    }

    override fun toString() = "EntryAutosave(***)"
}
