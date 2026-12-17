package app.privatediary.ui.templates

import app.privatediary.data.TemplateStore
import app.privatediary.domain.Autosaver
import app.privatediary.domain.UnsavedWork
import app.privatediary.data.wellFormed
import kotlin.coroutines.EmptyCoroutineContext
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

internal data class TemplateText(val name: String, val body: String) {
    val blank: Boolean get() = name.isBlank() && body.isBlank()

    override fun toString() = "TemplateText"
}

/**
 * Saves the template being written, by the same rules as an entry (`EntryAutosave`, SPEC 4.4): created at its first
 * text, 2 s after the last key, at least every 10 s, and by the lock, after which it leaves RAM.
 *
 * It never overwrites what something else wrote (BACKLOG, like an entry): when the template is no longer as this
 * editor last saw it ([known]), or is gone, the text becomes a new template named by [recoveredName], and the editor
 * goes on with that one ([recovered]).
 */
internal class TemplateAutosave(
    templateId: String?,
    /** The id a new template gets, before it exists: a creation that was cut short is not made twice. */
    val newId: String,
    private val store: TemplateStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val recoveredName: (String) -> String,
    known: TemplateText? = null,
    private val onCreated: (String) -> Unit,
) : UnsavedWork {
    /** The template as this editor last saw it in the store; null: not read yet, or not created yet. */
    @Volatile
    var known: TemplateText? = known
        private set

    @Volatile
    private var recoveryId: String? = null

    private val mutableRecovered = MutableStateFlow<String?>(null)

    /** The name of the new template the text went to, after the old one was changed or deleted by something else. */
    val recovered: StateFlow<String?> = mutableRecovered.asStateFlow()

    /** The store holds [text] for this template, as the editor shows it. */
    fun loaded(text: TemplateText) {
        known = text
    }
    @Volatile
    var templateId: String? = templateId
        private set

    private val mutex = Mutex()
    private val saver = Autosaver<TemplateText>(scope, io) { save(it) }

    val failed: StateFlow<Boolean> get() = saver.failed
    val unsaved: TemplateText? get() = saver.unsaved
    override val hasUnsaved: Boolean get() = saver.hasUnsaved

    fun edit(text: TemplateText) = saver.edit(text)

    override suspend fun flush() = saver.flush()

    suspend fun trySave(): Boolean = saver.trySave()

    override fun discard() = saver.discard()

    private suspend fun save(typed: TemplateText) = mutex.withLock {
        // As SQLite gives it back (half an emoji becomes U+FFFD): otherwise every save would look like a change.
        val text = TemplateText(typed.name.wellFormed(), typed.body.wellFormed())
        val id = templateId
        when {
            id != null && changedElsewhere(id, text) -> create(TemplateText(recoveredName(text.name), text.body), true)
            id != null -> finishing {
                withContext(io) { store.save(id, text.name, text.body) }
                known = text
            }
            text.blank -> Unit
            else -> create(text, recovery = false)
        }
    }

    /**
     * True when the stored template is no longer what this editor last saw (not when it was never read). The text
     * about to be written is no change either: a write whose end this editor did not hear of (cut by a lock).
     */
    private suspend fun changedElsewhere(id: String, text: TemplateText): Boolean {
        val seen = known ?: return false
        val stored = withContext(io) { store.get(id) }?.let { TemplateText(it.name, it.body) }
        return stored != seen && stored != text
    }

    /** As for an entry: what has begun is finished while the editor is open; the lock stays bounded. */
    private suspend fun finishing(block: suspend () -> Unit) =
        withContext(if (scope.isActive) NonCancellable else EmptyCoroutineContext) { block() }

    private suspend fun create(text: TemplateText, recovery: Boolean) = finishing {
        // One id per recovery until it is written: a creation cut short is finished, not made twice.
        val id = if (recovery) recoveryId ?: store.newId().also { recoveryId = it } else newId
        val created = withContext(io) { store.create(text.name, text.body, id) }
        templateId = created.id
        known = text
        if (recovery) recoveryId = null
        onCreated(created.id)
        if (recovery) mutableRecovered.value = text.name
    }

    override fun toString() = "TemplateAutosave(***)"
}
