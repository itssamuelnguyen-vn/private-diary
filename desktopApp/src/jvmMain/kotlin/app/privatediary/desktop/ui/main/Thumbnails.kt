package app.privatediary.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** Small previews of a draft's images, decoded in RAM only (no disk cache, SPEC 9.2). */
object Thumbnails {
    /** Long side of a thumbnail: twice the 168 dp tile, so it stays sharp on a 200 % display. */
    const val SIDE_PX: Int = 336

    /** A thumbnail of the (already normalized) image [bytes], or null if it cannot be decoded. Wipes [bytes]. */
    fun make(bytes: ByteArray): ImageBitmap? = try {
        Image.makeFromEncoded(bytes).use { image ->
            val scale = minOf(1f, SIDE_PX.toFloat() / max(image.width, image.height))
            val w = max(1, (image.width * scale).roundToInt())
            val h = max(1, (image.height * scale).roundToInt())
            Surface.makeRasterN32Premul(w, h).use { surface ->
                surface.canvas.drawImageRect(
                    image,
                    Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                    Rect.makeWH(w.toFloat(), h.toFloat()),
                    FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                    null,
                    true,
                )
                surface.makeImageSnapshot().toComposeImageBitmap()
            }
        }
    } catch (expected: IllegalArgumentException) {
        null
    } finally {
        bytes.fill(0)
    }
}
