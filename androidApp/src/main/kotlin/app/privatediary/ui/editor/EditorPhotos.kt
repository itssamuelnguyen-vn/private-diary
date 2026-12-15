package app.privatediary.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoInfo
import app.privatediary.domain.PhotoSizing
import app.privatediary.security.SessionLockedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The photos of the entry being edited (SPEC 4.4, phase 3a), part of [EditorViewModel] and living in its [scope]:
 * only photo ids are kept here, never image data. [ensureEntry] creates (or returns) the entry, so it exists before
 * its first photo. Adding runs the pipeline of `AddPhotos` off the main thread; leaving the editor cancels the photos
 * still being added (those already stored stay).
 */
class EditorPhotos(
    private val scope: CoroutineScope,
    private val actions: PhotoActions,
    private val io: CoroutineDispatcher,
    private val ensureEntry: suspend () -> String?,
) {
    var list: List<PhotoInfo> by mutableStateOf(emptyList())
        private set
    var adding by mutableStateOf(false)
        private set

    /** What the last [add] did, until the user dismisses it; null when there is nothing to say. */
    var report: AddPhotos.Result? by mutableStateOf(null)
        private set

    /** How many photos the entry can still take (SPEC 4.4: at most 20). */
    val left: Int get() = PhotoSizing.remaining(list.size)

    private var entryId: String? = null

    /** Loads the photos of [id] (the editor's entry). */
    suspend fun load(id: String) {
        entryId = id
        list = withContext(io) { actions.photos(id) }
    }

    /** Adds the photos the picker returned ([uris]); the entry is created first if it is new. */
    fun add(uris: List<String>) {
        if (uris.isEmpty() || adding) return
        adding = true
        scope.launch {
            try {
                unlessLocked {
                    val id = ensureEntry() ?: return@unlessLocked
                    entryId = id
                    report = failSafe { actions.add(id, uris) } ?: AddPhotos.Result.Failed(0)
                    list = withContext(io) { actions.photos(id) }
                }
            } finally {
                adding = false
            }
        }
    }

    /** Removes photo [photoId] for good (the screen asked first). */
    fun remove(photoId: String) {
        val id = entryId ?: return
        scope.launch {
            unlessLocked {
                failSafe { withContext(io) { actions.remove(photoId) } }
                list = withContext(io) { actions.photos(id) }
            }
        }
    }

    fun dismissReport() {
        report = null
    }

    /**
     * Boundary of a screen action (CONVENTION 3.2): a database error (disk full, I/O) becomes null, never a crash; a
     * lock and a cancellation go on as they are.
     */
    private suspend fun <T> failSafe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SessionLockedException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) { // SQLite or I/O: reported, not rethrown
        null
    }

    /** The app locked meanwhile: the editor is about to be dropped with the back stack (SPEC 6.6). */
    private suspend fun unlessLocked(block: suspend () -> Unit) {
        try {
            block()
        } catch (expected: SessionLockedException) {
            // Nothing to show: the screen goes.
        }
    }

    override fun toString() = "EditorPhotos(${list.size})"
}
