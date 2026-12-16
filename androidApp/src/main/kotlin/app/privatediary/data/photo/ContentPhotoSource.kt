package app.privatediary.data.photo

import android.content.ContentResolver
import androidx.core.net.toUri
import app.privatediary.domain.GuardedInput
import app.privatediary.domain.PhotoException
import app.privatediary.domain.PhotoSource
import java.io.IOException

/**
 * Reads a photo the system Photo Picker returned (SPEC 4.4: no permission to read the gallery) straight into RAM,
 * bounded, with [check] before every read (lock, cancellation). Nothing is copied to a cache or temporary file.
 */
class ContentPhotoSource(private val resolver: ContentResolver) : PhotoSource {
    override fun read(uri: String, maxBytes: Int, check: () -> Unit): ByteArray {
        val document = try {
            resolver.openAssetFileDescriptor(uri.toUri(), "r")
        } catch (expected: IOException) {
            null
        } catch (expected: SecurityException) {
            null
        } catch (expected: IllegalArgumentException) {
            null
        } ?: throw PhotoException.Unreadable()
        return try {
            document.use {
                it.createInputStream().use { s -> WipingBuffer.readAll(GuardedInput(s, check), maxBytes, it.length) }
            }
        } catch (expected: IOException) {
            throw PhotoException.Unreadable()
        }
    }
}
