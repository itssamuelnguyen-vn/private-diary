package app.privatediary.data.photo

import android.database.SQLException
import app.privatediary.data.backup.AttachmentLostException
import app.privatediary.domain.PhotoException
import app.privatediary.domain.PhotoFile
import app.privatediary.domain.PhotoStore
import app.privatediary.security.SessionLockedException
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** What there is to show of a photo. */
sealed interface PhotoImage<out V> {
    class Ready<out V>(val image: V) : PhotoImage<V>

    /** The photo is in the diary but cannot be shown: its file is missing, altered, cut short or no picture. */
    data object Damaged : PhotoImage<Nothing>

    /** The photo could not be loaded this time (out of memory, read or database error): trying again may work. */
    data object NotLoaded : PhotoImage<Nothing>

    /** Nothing to show and nothing wrong: the app locked, or the photo was removed. */
    data object Gone : PhotoImage<Nothing>
}

/**
 * Photos for display (SPEC 4.3, 4.5; phase 3a): read the encrypted file, decrypt it into RAM, decode it for the size
 * shown ([decode]: long edge at most `maxEdge`), wipe the plaintext, keep the image in [cache] (RAM only). Never
 * after a lock: the generation is read before the work and [PhotoCache.put] refuses an image decoded under an
 * earlier one, so a decode that finishes after a lock is released and never returned.
 *
 * At most [MAX_AT_ONCE] photos are read and decoded at the same time: each needs about three times its file in RAM,
 * and an entry from a transfer package may hold any number of photos (review phase-3a #2).
 */
class PhotoImages<V : Any>(
    private val store: PhotoStore,
    private val readFile: (fileName: String, photoId: String, fileKey: ByteArray) -> ByteArray,
    private val decode: (plaintext: ByteArray, maxEdge: Int) -> V,
    private val cache: PhotoCache<V>,
    private val io: CoroutineDispatcher,
) {
    private val turns = Semaphore(MAX_AT_ONCE)

    /**
     * The image of photo [photoId] for a long edge of at most [maxEdge] px. A lost or altered file is
     * [PhotoImage.Damaged], never ignored (SPEC 6.4, 6.7); a failure that may pass is [PhotoImage.NotLoaded], so a
     * healthy photo is never called damaged. Never throws except for cancellation.
     */
    suspend fun load(photoId: String, maxEdge: Int): PhotoImage<V> {
        val generation = cache.generation()
        cache.get(generation, photoId, maxEdge)?.let { return PhotoImage.Ready(it) }
        return withContext(io) {
            turns.withPermit {
                when (val image = decoded(photoId, maxEdge)) {
                    is PhotoImage.Ready ->
                        if (cache.put(generation, photoId, maxEdge, image.image)) image else PhotoImage.Gone
                    else -> image
                }
            }
        }
    }

    /** Drops the cached images of a removed photo. */
    fun forget(photoId: String) = cache.forget(photoId)

    private suspend fun decoded(photoId: String, maxEdge: Int): PhotoImage<V> = try {
        store.file(photoId)?.let { PhotoImage.Ready(decoded(photoId, it, maxEdge)) } ?: PhotoImage.Gone
    } catch (expected: SessionLockedException) {
        PhotoImage.Gone
    } catch (expected: AttachmentLostException) {
        PhotoImage.Damaged
    } catch (expected: CryptoException) {
        PhotoImage.Damaged
    } catch (expected: PhotoException) {
        PhotoImage.Damaged
    } catch (expected: IOException) {
        PhotoImage.NotLoaded
    } catch (expected: SQLException) {
        PhotoImage.NotLoaded
    } catch (expected: OutOfMemoryError) {
        // One picture too large for what is left of the heap: the rest of the entry stays usable.
        PhotoImage.NotLoaded
    }

    private fun decoded(photoId: String, file: PhotoFile, maxEdge: Int): V {
        val plaintext = try {
            readFile(file.fileName, photoId, file.fileKey)
        } finally {
            file.fileKey.wipe()
        }
        try {
            return decode(plaintext, maxEdge)
        } finally {
            plaintext.wipe()
        }
    }

    private companion object {
        const val MAX_AT_ONCE = 2
    }
}
