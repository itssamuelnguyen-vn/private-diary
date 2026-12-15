package app.privatediary.domain

import kotlin.math.max
import kotlin.math.roundToInt

/** A width and a height in pixels. */
data class PixelSize(val width: Int, val height: Int)

/** What a photo is re-encoded to (SPEC 3.2 `mime`: after normalisation only these two). */
enum class PhotoFormat(val mime: String) {
    JPEG("image/jpeg"),
    WEBP("image/webp"),
}

/**
 * The numbers of the photo pipeline (SPEC 4.4), the same as the desktop's (SPEC 5.2), in one place so they are tested
 * on the JVM: at most [MAX_PER_ENTRY] photos per entry; a source of at most [MAX_INPUT_BYTES] bytes, each edge at
 * most [MAX_SOURCE_EDGE] px and at most [MAX_SOURCE_PIXELS] pixels (checked from the header, before decoding); the
 * stored photo has its long edge at most [MAX_LONG_EDGE] px (never upscaled) and is JPEG at [QUALITY], or WebP when
 * it has transparency.
 */
object PhotoSizing {
    const val MAX_PER_ENTRY = 20
    const val MAX_LONG_EDGE = 2560
    const val QUALITY = 85
    const val MAX_INPUT_BYTES = 64 * 1024 * 1024
    const val MAX_SOURCE_EDGE = 16_384
    const val MAX_SOURCE_PIXELS = 100_000_000L

    /** True when a source of [width] x [height] px (as its header says) may be decoded at all. */
    fun sourceAllowed(width: Int, height: Int): Boolean =
        width in 1..MAX_SOURCE_EDGE && height in 1..MAX_SOURCE_EDGE && width.toLong() * height <= MAX_SOURCE_PIXELS

    /**
     * The size to decode [width] x [height] to: the long edge at most [maxEdge], the aspect ratio kept, never larger
     * than the source (no upscaling), never below 1 px.
     */
    fun targetSize(width: Int, height: Int, maxEdge: Int = MAX_LONG_EDGE): PixelSize {
        require(width > 0 && height > 0 && maxEdge > 0) { "sizes are positive" }
        val long = max(width, height)
        if (long <= maxEdge) return PixelSize(width, height)
        val scale = maxEdge.toDouble() / long
        val w = (width * scale).roundToInt().coerceIn(1, maxEdge)
        val h = (height * scale).roundToInt().coerceIn(1, maxEdge)
        return PixelSize(w, h)
    }

    /** JPEG for an opaque picture, WebP (keeps the transparency) for one with any transparent pixel. */
    fun format(hasTransparency: Boolean): PhotoFormat = if (hasTransparency) PhotoFormat.WEBP else PhotoFormat.JPEG

    /** How many photos an entry that has [existing] can still take (0 when full). */
    fun remaining(existing: Int): Int = (MAX_PER_ENTRY - existing).coerceIn(0, MAX_PER_ENTRY)
}
