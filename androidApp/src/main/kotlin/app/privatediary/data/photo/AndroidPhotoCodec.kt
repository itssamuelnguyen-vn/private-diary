package app.privatediary.data.photo

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import app.privatediary.domain.NormalizedPhoto
import app.privatediary.domain.PhotoCodec
import app.privatediary.domain.PhotoException
import app.privatediary.domain.PhotoFormat
import app.privatediary.domain.PhotoSizing
import java.io.IOException
import java.nio.ByteBuffer

/**
 * The image pipeline of SPEC 4.4 on Android (phase 3a), all in RAM: `ImageDecoder` (no library, no Coil) decodes
 * from the bytes, turned upright by the EXIF orientation and shrunk while decoding (target size: long edge at most
 * 2560 px, never upscaled), into a software bitmap; `Bitmap.compress` re-encodes it as JPEG 85 or, with any
 * transparent pixel, WebP 85. The encoder writes no EXIF, XMP or GPS. The limits of [PhotoSizing] are checked from
 * the header, before any pixel is decoded. Every bitmap is erased and recycled when dropped.
 */
class AndroidPhotoCodec : PhotoCodec {
    override fun normalize(input: ByteArray): NormalizedPhoto {
        if (input.size > PhotoSizing.MAX_INPUT_BYTES) throw PhotoException.TooLarge()
        val bitmap = decode(input, PhotoSizing.MAX_LONG_EDGE)
        try {
            val format = PhotoSizing.format(hasTransparency(bitmap))
            val out = WipingBuffer(bitmap.width * bitmap.height / BYTES_GUESS_DIVISOR)
            try {
                val written = bitmap.compress(compressFormat(format), PhotoSizing.QUALITY, out)
                if (!written) throw PhotoException.NotAnImage()
                return NormalizedPhoto(out.takeBytes(), format, bitmap.width, bitmap.height)
            } finally {
                out.wipe()
            }
        } finally {
            bitmap.drop()
        }
    }

    /**
     * Decodes [input] upright with its long edge at most [maxEdge] px, as a mutable software bitmap (so it can be
     * erased). Throws [PhotoException.TooLarge] for a source above the limits, [PhotoException.NotAnImage] otherwise.
     */
    fun decode(input: ByteArray, maxEdge: Int): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(input))) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (!PhotoSizing.sourceAllowed(w, h)) throw PhotoException.TooLarge()
            val target = PhotoSizing.targetSize(w, h, maxEdge)
            decoder.setTargetSize(target.width, target.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            // A truncated file is an error, never a half-grey picture.
            decoder.setOnPartialImageListener { false }
        }.also(::dropGainmap)
    } catch (expected: IOException) {
        throw PhotoException.NotAnImage()
    } catch (expected: IllegalArgumentException) {
        throw PhotoException.NotAnImage()
    }

    /**
     * Android 14 and later attach the HDR gain map of an Ultra HDR photo to the bitmap, and the JPEG encoder would
     * then write it back with an XMP block: a second picture and metadata SPEC 4.4 does not allow (review #4).
     */
    private fun dropGainmap(bitmap: Bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val contents = bitmap.gainmap?.gainmapContents ?: return
        bitmap.gainmap = null
        contents.drop()
    }

    /** True when any pixel is not fully opaque (a PNG with an unused alpha channel is opaque: JPEG). */
    private fun hasTransparency(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val row = IntArray(bitmap.width)
        try {
            return (0 until bitmap.height).any { y ->
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                row.any { (it ushr ALPHA_SHIFT) != OPAQUE }
            }
        } finally {
            row.fill(0)
        }
    }

    private fun compressFormat(format: PhotoFormat): Bitmap.CompressFormat = when {
        format == PhotoFormat.JPEG -> Bitmap.CompressFormat.JPEG
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Bitmap.CompressFormat.WEBP_LOSSY
        // API 29: WEBP at a quality below 100 is lossy, the same as WEBP_LOSSY (deprecated from API 30 only).
        else -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
    }

    private companion object {
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 0xFF

        /** A first guess of the encoded size (about half a byte per pixel); the buffer grows if needed. */
        const val BYTES_GUESS_DIVISOR = 2
    }
}

/** Erases the pixels of a bitmap the app no longer needs, then frees it (SPEC 6.6: wipe plaintext after use). */
fun Bitmap.drop() {
    if (isRecycled) return
    if (isMutable) eraseColor(0)
    recycle()
}
