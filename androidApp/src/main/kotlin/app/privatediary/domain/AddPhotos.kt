package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Adds picked photos to an entry (SPEC 4.4, 3.4, 6.4; phase 3a). Per photo, off the main thread: read the document
 * into RAM (at most 64 MiB) → decode upright and shrink (long edge 2560 px) → re-encode JPEG/WebP (no EXIF, no GPS)
 * → encrypt into a new file with a new key ([AttachmentStore.write], format 6.4: nothing plain ever reaches the disk)
 * → insert the `attachments` row in a transaction that enforces the 20-photo limit. Plaintext arrays are wiped as
 * soon as they are no longer needed.
 *
 * Lock or cancellation ([SessionGuard], checked before every read, decode, encryption and insert, and inside the
 * insert transaction): the work stops; a file written without a committed row is deleted (NonCancellable); photos
 * already committed stay. A stop caused by a lock leaves a one-time notice in RAM ([takeNotice]), shown after the
 * unlock. Process death: the file is written before its row, so only an orphan file can remain, deleted by the
 * open-time sweep after its 10-minute grace time (SPEC 7.5). Every photo first counts the entry's photos in the
 * database, so the database of this session is open, and its open-time sweep has run, before any file is written.
 */
class AddPhotos(
    private val session: SessionManager,
    private val store: PhotoStore,
    private val files: AttachmentStore,
    private val codec: PhotoCodec,
    private val source: PhotoSource,
    private val sha256Hex: (ByteArray) -> String,
    private val newId: () -> String,
    private val clock: () -> Long,
    private val io: CoroutineDispatcher,
) {
    /** What a call of [add] did. */
    sealed interface Result {
        /**
         * Every picked photo was handled: [added] stored; [notImages] unreadable or not pictures; [tooLarge] above
         * the limits; [overLimit] refused because the entry reached 20 photos.
         */
        data class Done(val added: Int, val notImages: Int, val tooLarge: Int, val overLimit: Int) : Result

        /** Stopped by a lock: [added] were stored before it; the rest were not added. */
        data class Stopped(val added: Int) : Result

        /** The entry was deleted or moved to the trash meanwhile: [added] were stored before; the rest were not. */
        data class EntryGone(val added: Int) : Result

        /** A photo could not be stored (disk full, write error): [added] were stored before; the rest were not. */
        data class Failed(val added: Int) : Result
    }

    private enum class Outcome { ADDED, NOT_IMAGE, TOO_LARGE, FULL, NO_ENTRY }

    private class Tally {
        val counts = IntArray(Outcome.entries.size)
        val added: Int get() = counts[Outcome.ADDED.ordinal]

        fun done() = Result.Done(
            added,
            counts[Outcome.NOT_IMAGE.ordinal],
            counts[Outcome.TOO_LARGE.ordinal],
            counts[Outcome.FULL.ordinal],
        )
    }

    private val stoppedByLock = AtomicBoolean(false)

    /**
     * Adds the photos [uris] to entry [entryId], in order. Throws `CancellationException` when the calling coroutine
     * is cancelled (after the cleanup).
     */
    suspend fun add(entryId: String, uris: List<String>): Result {
        val generation = session.lockGeneration()
        val guard = SessionGuard(session, currentCoroutineContext()[Job])
        val tally = Tally()
        return try {
            addAll(entryId, uris, guard, tally)
        } catch (expected: SessionLockedException) {
            stoppedByLock.set(true)
            Result.Stopped(tally.added)
        } catch (expected: IOException) {
            // The file of the photo that failed was deleted (or never written); a full disk stays full: stop.
            Result.Failed(tally.added)
        } catch (e: CancellationException) {
            if (session.lockGeneration() != generation) stoppedByLock.set(true)
            throw e
        }
    }

    private suspend fun addAll(entryId: String, uris: List<String>, guard: SessionGuard, tally: Tally): Result {
        for ((index, uri) in uris.withIndex()) {
            when (val outcome = addOne(entryId, uri, guard)) {
                Outcome.NO_ENTRY -> return Result.EntryGone(tally.added)
                Outcome.FULL -> {
                    tally.counts[Outcome.FULL.ordinal] += uris.size - index
                    break
                }
                else -> tally.counts[outcome.ordinal]++
            }
        }
        return tally.done()
    }

    /** True once after a lock stopped adding photos (RAM only); the notice is then consumed. */
    fun takeNotice(): Boolean = stoppedByLock.getAndSet(false)

    private suspend fun addOne(entryId: String, uri: String, guard: SessionGuard): Outcome = withContext(io) {
        guard.check()
        if (store.count(entryId) >= PhotoSizing.MAX_PER_ENTRY) return@withContext Outcome.FULL
        guard.check()
        val photo = try {
            normalized(uri, guard)
        } catch (expected: PhotoException.TooLarge) {
            return@withContext Outcome.TOO_LARGE
        } catch (expected: PhotoException) {
            return@withContext Outcome.NOT_IMAGE
        } catch (expected: OutOfMemoryError) {
            // Within the limits, but more than this phone's heap can take now; its arrays are already wiped.
            return@withContext Outcome.TOO_LARGE
        }
        try {
            guard.check()
            stored(entryId, photo, guard)
        } finally {
            photo.bytes.wipe()
        }
    }

    private fun normalized(uri: String, guard: SessionGuard): NormalizedPhoto {
        val input = source.read(uri, PhotoSizing.MAX_INPUT_BYTES, guard::check)
        try {
            guard.check()
            return codec.normalize(input)
        } finally {
            input.wipe()
        }
    }

    private suspend fun stored(entryId: String, photo: NormalizedPhoto, guard: SessionGuard): Outcome {
        val id = newId()
        val sha256 = sha256Hex(photo.bytes)
        val file = files.write(id, photo.bytes)
        var committed = false
        try {
            val row = NewPhoto(
                id, entryId, photo.format.mime, file.fileName, file.fileKey, photo.bytes.size.toLong(),
                photo.width, photo.height, sha256, clock(),
            )
            // NonCancellable: a cancellation must never be reported (and the file deleted) for a committed row. The
            // guard still stops the transaction itself, before the insert, on a lock or a cancellation.
            val result = withContext(NonCancellable) { store.insert(row, PhotoSizing.MAX_PER_ENTRY, guard::check) }
            committed = result == PhotoInsert.INSERTED
            return when (result) {
                PhotoInsert.INSERTED -> Outcome.ADDED
                PhotoInsert.FULL -> Outcome.FULL
                PhotoInsert.NO_ENTRY -> Outcome.NO_ENTRY
            }
        } finally {
            file.fileKey.wipe()
            if (!committed) withContext(NonCancellable) { files.delete(file.fileName) }
        }
    }
}
