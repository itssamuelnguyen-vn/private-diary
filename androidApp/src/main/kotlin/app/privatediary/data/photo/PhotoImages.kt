package app.privatediary.data.photo

import app.privatediary.domain.PhotoException
import app.privatediary.domain.PhotoStore
import app.privatediary.security.SessionLockedException
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Photos for display (SPEC 4.3, 4.5; phase 3a): read the encrypted file, decrypt it into RAM, decode it for the size
 * shown ([decode]: long edge at most `maxEdge`), wipe the plaintext, keep the image in [cache] (RAM only). Never
 * after a lock: the generation is read before the work and [PhotoCache.put] refuses an image decoded under an
 * earlier one, so a decode that finishes after a lock is released and never returned.
 */
class PhotoImages<V : Any>(
    private val store: PhotoStore,
    private val readFile: (fileName: String, photoId: String, fileKey: ByteArray) -> ByteArray,
    private val decode: (plaintext: ByteArray, maxEdge: Int) -> V,
    private val cache: PhotoCache<V>,
    private val io: CoroutineDispatcher,
) {
    /**
     * The image of photo [photoId] for a long edge of at most [maxEdge] px, or null: locked, no such photo, or a
     * missing, damaged or unreadable file (shown as a placeholder). Never throws except for cancellation.
     */
    suspend fun load(photoId: String, maxEdge: Int): V? {
        val generation = cache.generation()
        cache.get(generation, photoId, maxEdge)?.let { return it }
        return withContext(io) {
            val image = try {
                decoded(photoId, maxEdge)
            } catch (expected: SessionLockedException) {
                null
            } catch (expected: IOException) {
                null
            } catch (expected: CryptoException) {
                null
            } catch (expected: PhotoException) {
                null
            }
            image?.takeIf { cache.put(generation, photoId, maxEdge, it) }
        }
    }

    /** Drops the cached images of a removed photo. */
    fun forget(photoId: String) = cache.forget(photoId)

    private suspend fun decoded(photoId: String, maxEdge: Int): V? {
        val file = store.file(photoId) ?: return null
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
}
