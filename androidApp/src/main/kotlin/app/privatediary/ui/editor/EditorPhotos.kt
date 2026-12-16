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

    /** The photos of the entry could not be read: [list] may be empty or out of date ([retryList]). */
    var listFailed by mutableStateOf(false)
        private set

    /** The last removal failed: the photo is still there. */
    var removeFailed by mutableStateOf(false)
        private set

    /** The system picker is being opened or is open. */
    var picking by mutableStateOf(false)
        private set

    /** How many photos the entry can still take (SPEC 4.4: at most 20). */
    val left: Int get() = PhotoSizing.remaining(list.size)

    private var entryId: String? = null

    /** Loads the photos of [id] (the editor's entry). */
    suspend fun load(id: String) {
        entryId = id
        refresh(id)
    }

    /** Adds the photos the picker returned ([uris]); the entry is created first if it is new. */
    fun add(uris: List<String>) {
        if (uris.isEmpty() || adding) return
        adding = true
        scope.launch {
            try {
                unlessLocked {
                    report = failSafe {
                        ensureEntry()?.let { id ->
                            entryId = id
                            actions.add(id, uris)
                        }
                    } ?: AddPhotos.Result.Failed(0)
                    entryId?.let { refresh(it) }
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
                removeFailed = failSafe { withContext(io) { actions.remove(photoId) } } == null
                refresh(id)
            }
        }
    }

    /** Reads the photo ids again; a list that cannot be read stays as it was. */
    private suspend fun refresh(id: String) {
        val read = failSafe { withContext(io) { actions.photos(id) } }
        listFailed = read == null
        if (read != null) list = read
    }

    /** Reads the photos again after [listFailed]. */
    fun retryList() {
        val id = entryId ?: return
        scope.launch { unlessLocked { refresh(id) } }
    }

    /** Call right before launching the picker. False: do not launch it, one is open already (a double tap). */
    fun startPicking(): Boolean = !picking.also { picking = true }

    /** The picker answered, whatever the answer, or could not be opened. */
    fun pickerClosed() {
        picking = false
    }

    fun dismissReport() {
        report = null
        removeFailed = false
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
