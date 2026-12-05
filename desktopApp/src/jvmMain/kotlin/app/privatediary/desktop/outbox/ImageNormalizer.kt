package app.privatediary.desktop.outbox

import kotlin.math.max
import kotlin.math.roundToInt
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** Why an image cannot be attached. Messages hold no data and no path. */
sealed class ImageException(message: String) : Exception(message) {
    /** Not a picture the decoder understands, or a damaged one. */
    class NotAnImage : ImageException("Not a readable image")

    /** File, side or pixel count above the limits of [ImageNormalizer]. */
    class TooLarge : ImageException("Image too large")
}

/** A re-encoded image ready for the outbox (SPEC 4.4). toString holds no image data. */
class NormalizedImage(val bytes: ByteArray, val mime: String, val width: Int, val height: Int) {
    override fun toString(): String = "NormalizedImage($mime, ${width}x$height)"
}

/**
 * The image pipeline of SPEC 4.4 and 5.2, all in RAM (nothing is written to disk; the caller encrypts the result
 * into the outbox): decode with Skia (part of Compose Desktop, no extra library), turn upright by the EXIF
 * orientation Skia reads (`Codec.encodedOrigin`), shrink so the long side is at most [MAX_SIDE] px, and re-encode
 * as JPEG (quality [QUALITY]) or, when the picture has transparency, WebP. Re-encoding writes no EXIF, XMP or GPS
 * and no colour profile.
 *
 * Limits checked before decoding: [maxInputBytes] (64 MiB), each side at most [MAX_SOURCE_SIDE], at most
 * [maxSourcePixels] (100 MP, about 400 MB of native memory while decoding).
 */
class ImageNormalizer(
    private val maxInputBytes: Int = MAX_INPUT_BYTES,
    private val maxSourcePixels: Long = MAX_SOURCE_PIXELS,
) {
    /** Throws [ImageException.NotAnImage] or [ImageException.TooLarge]. */
    fun normalize(input: ByteArray): NormalizedImage {
        if (input.size > maxInputBytes) throw ImageException.TooLarge()
        val codec = open(input)
        val w = codec.width
        val h = codec.height
        checkSize(w, h)
        val pixels = decode(codec)
        val origin = codec.encodedOrigin
        val (uprightW, uprightH) = if (origin.swapsWidthHeight()) h to w else w to h
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(uprightW, uprightH))
        val outW = max(1, (uprightW * scale).roundToInt())
        val outH = max(1, (uprightH * scale).roundToInt())
        val opaque = pixels.computeIsOpaque()
        val surface = Surface.makeRasterN32Premul(outW, outH)
        val canvas = surface.canvas
        canvas.clear(if (opaque) Color.WHITE else Color.TRANSPARENT)
        canvas.scale(outW.toFloat() / uprightW, outH.toFloat() / uprightH)
        canvas.concat(origin.toMatrix(uprightW, uprightH))
        Image.makeFromBitmap(pixels).use { image ->
            val all = Rect.makeWH(w.toFloat(), h.toFloat())
            canvas.drawImageRect(image, all, all, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
        }
        pixels.close()
        val format = if (opaque) EncodedImageFormat.JPEG else EncodedImageFormat.WEBP
        val encoded = surface.makeImageSnapshot().use { it.encodeToData(format, QUALITY) }
        surface.close()
        return NormalizedImage(
            encoded?.bytes ?: throw ImageException.NotAnImage(), if (opaque) MIME_JPEG else MIME_WEBP, outW, outH,
        )
    }

    private fun checkSize(w: Int, h: Int) {
        if (w > MAX_SOURCE_SIDE || h > MAX_SOURCE_SIDE || w.toLong() * h > maxSourcePixels) {
            throw ImageException.TooLarge()
        }
    }

    private fun open(input: ByteArray): Codec = try {
        Codec.makeFromData(Data.makeFromBytes(input))
    } catch (expected: IllegalArgumentException) {
        throw ImageException.NotAnImage()
    } catch (expected: IllegalStateException) {
        throw ImageException.NotAnImage()
    }

    private fun decode(codec: Codec): Bitmap = try {
        codec.readPixels()
    } catch (expected: IllegalArgumentException) {
        throw ImageException.NotAnImage()
    } catch (expected: IllegalStateException) {
        throw ImageException.NotAnImage()
    }

    companion object {
        /** SPEC 4.4: long side at most 2560 px. */
        const val MAX_SIDE: Int = 2560
        const val QUALITY: Int = 85
        const val MAX_INPUT_BYTES: Int = 64 * 1024 * 1024
        const val MAX_SOURCE_SIDE: Int = 16384
        const val MAX_SOURCE_PIXELS: Long = 100_000_000L
        const val MIME_JPEG: String = "image/jpeg"
        const val MIME_WEBP: String = "image/webp"
    }
}
