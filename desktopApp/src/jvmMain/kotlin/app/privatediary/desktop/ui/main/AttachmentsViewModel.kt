package app.privatediary.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import app.privatediary.desktop.outbox.Draft
import app.privatediary.desktop.outbox.DraftAttachment
import app.privatediary.desktop.outbox.ImageException
import app.privatediary.desktop.outbox.ImageNormalizer
import app.privatediary.desktop.outbox.NormalizedImage
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.ui.ScreenModel
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why some images were not added. */
enum class AttachmentProblem { NOT_AN_IMAGE, TOO_LARGE, TOO_MANY, READ_FAILED, SAVE_FAILED, PICKER_FAILED }

/**
 * Images of the draft in the editor (SPEC 4.4, 5.2): dropped or picked files are read into RAM, normalized
 * ([ImageNormalizer]: upright, ≤ 2560 px, no EXIF) and encrypted into the outbox; the plaintext arrays are wiped as
 * soon as the store has them. Thumbnails live in RAM only.
 */
class AttachmentsViewModel(
    private val session: DesktopSession,
    private val images: ImageNormalizer,
    private val editor: EditorViewModel,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    /** Removes an image later, as a confirmed destruction (SPEC 5.2, 5.3: never lost to a lock). */
    private val onRemove: (PendingDestroy.Attachment) -> Unit,
    /** [Draft] without the images whose removal is pending. */
    private val visible: (Draft) -> Draft,
) : ScreenModel(scope, io) {
    private val mutableThumbnails = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    private val mutableProblem = MutableStateFlow<AttachmentProblem?>(null)

    val thumbnails: StateFlow<Map<String, ImageBitmap>> = mutableThumbnails.asStateFlow()
    val problem: StateFlow<AttachmentProblem?> = mutableProblem.asStateFlow()

    /** The app locked: the thumbnails (decrypted images) are dropped, and nothing loading now is shown. */
    fun onLocked() {
        markDropped()
        mutableThumbnails.value = emptyMap()
        mutableProblem.value = null
    }

    /** Loads the thumbnails of [itemId]'s [attachments] (decrypted one by one, in RAM). */
    fun load(itemId: String?, attachments: List<DraftAttachment>) {
        mutableThumbnails.value = emptyMap()
        if (itemId == null || attachments.isEmpty()) return
        background({
            attachments.mapNotNull { att ->
                outbox { it.readAttachment(itemId, att.id) }?.let(Thumbnails::make)?.let { att.id to it }
            }.toMap()
        }) { mutableThumbnails.value = it }
    }

    /**
     * Opens the image picker ([pick], the native file dialog) and adds what was picked. The picker is the edge to the
     * platform: whatever it throws becomes [AttachmentProblem.PICKER_FAILED] in the editor, never a crash (it once
     * threw java.lang.Error and closed the app, 2026-12-05). Dropping files still works. If the app locked while the
     * dialog was open, what it returns is dropped.
     */
    fun pickAndAdd(pick: suspend () -> List<Path>) {
        scope.launch {
            val paths = try {
                pick()
            } catch (expected: CancellationException) {
                throw expected
            } catch (@Suppress("TooGenericExceptionCaught") expected: Throwable) { // boundary: the dialog failed
                if (expected is VirtualMachineError) throw expected
                mutableProblem.value = AttachmentProblem.PICKER_FAILED
                return@launch
            }
            if (!editor.isLocked) add(paths)
        }
    }

    /** Adds the image files at [paths] to the draft in the editor (saved first if it is new). */
    fun add(paths: List<Path>) {
        if (paths.isEmpty()) return
        scope.launch {
            mutableProblem.value = null
            val itemId = editor.save(createIfNew = true) ?: return@launch
            var problem: AttachmentProblem? = null
            var latest: Draft? = null
            withContext(io) {
                for (path in paths) {
                    val r = addOne(itemId, path)
                    if (r is Added) latest = r.draft
                    if (r is Failed) problem = r.problem
                }
            }
            mutableProblem.value = problem
            latest?.let(visible)?.let {
                editor.setAttachments(it.itemId, it.attachments)
                load(it.itemId, it.attachments)
            }
        }
    }

    /**
     * "Bỏ": the image leaves the editor and the thumbnails at once; the outbox removes it later ([onRemove]), so a
     * lock coming first never brings it back (SPEC 5.2).
     */
    fun remove(attachmentId: String) {
        val open = editor.state.value ?: return
        val itemId = open.itemId ?: return
        editor.setAttachments(itemId, open.attachments.filter { it.id != attachmentId })
        mutableThumbnails.update { it - attachmentId }
        onRemove(PendingDestroy.Attachment(itemId, attachmentId))
    }

    fun dismissProblem() {
        mutableProblem.value = null
    }

    private sealed interface AddResult

    private class Added(val draft: Draft) : AddResult

    private class Failed(val problem: AttachmentProblem) : AddResult

    private fun addOne(itemId: String, path: Path): AddResult =
        when (val n = read(path)?.let(::normalize) ?: Failed(AttachmentProblem.READ_FAILED)) {
            is Normalized -> store(itemId, n.image)
            else -> n
        }

    private class Normalized(val image: NormalizedImage) : AddResult

    /** Normalizes [raw] and wipes it. */
    private fun normalize(raw: ByteArray): AddResult = try {
        Normalized(images.normalize(raw))
    } catch (expected: ImageException.NotAnImage) {
        Failed(AttachmentProblem.NOT_AN_IMAGE)
    } catch (expected: ImageException.TooLarge) {
        Failed(AttachmentProblem.TOO_LARGE)
    } finally {
        raw.fill(0)
    }

    /** Encrypts [normalized] into the outbox and wipes it. */
    private fun store(itemId: String, normalized: NormalizedImage): AddResult {
        return try {
            outbox { store ->
                store.addAttachment(itemId, normalized.bytes, normalized.mime, normalized.width, normalized.height)
                store.load(itemId)
            }?.let(::Added) ?: Failed(AttachmentProblem.SAVE_FAILED)
        } catch (expected: OutboxException.TooManyAttachments) {
            Failed(AttachmentProblem.TOO_MANY)
        } catch (expected: OutboxException) {
            Failed(AttachmentProblem.SAVE_FAILED)
        } finally {
            normalized.bytes.fill(0)
        }
    }

    /** The whole file, or null if unreadable or above the normalizer's input limit (checked before reading). */
    private fun read(path: Path): ByteArray? = try {
        if (Files.size(path) > ImageNormalizer.MAX_INPUT_BYTES) null else Files.readAllBytes(path)
    } catch (expected: IOException) {
        null
    }

    private fun <T> outbox(block: (OutboxStore) -> T): T? = try {
        session.withOutbox(block)
    } catch (expected: SessionLockedException) {
        null
    } catch (expected: OutboxException.Closed) {
        null
    } catch (expected: OutboxException.Corrupted) {
        null
    } catch (expected: OutboxException.NotFound) {
        null
    }
}
