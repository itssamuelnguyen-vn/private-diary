package app.privatediary.ui.photos

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import app.privatediary.ui.theme.Diary
import kotlin.math.roundToInt

/** Decoded photos for display (phase 3a): `PhotoImages.load` in the app, a fake in the JVM tests. */
fun interface PhotoLoader {
    /** The photo [photoId] with its long edge at most [maxEdge] px; null when locked, missing or damaged. */
    suspend fun load(photoId: String, maxEdge: Int): Bitmap?
}

/** Long edges decoded for each use: a timeline thumbnail, the grids, the full-screen viewer (stored photos ≤ 2560). */
object PhotoSizes {
    const val THUMBNAIL = 256
    const val GRID = 512
    const val FULL = 2560
}

/**
 * One encrypted photo, decrypted and decoded in RAM only (no disk cache, SPEC 9.1), drawn into [modifier]'s box over
 * a `row`-coloured placeholder (also what a missing or damaged photo shows). The bitmap may be erased and recycled
 * by the lock (PhotoCache.clear): a recycled bitmap is never drawn.
 */
@Composable
fun EncryptedPhoto(
    photoId: String,
    maxEdge: Int,
    loader: PhotoLoader,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap by produceState<Bitmap?>(null, photoId, maxEdge, loader) { value = loader.load(photoId, maxEdge) }
    Box(modifier.background(Diary.colors.row)) {
        bitmap?.let { b ->
            val painter = remember(b) { RecycleSafePainter(b) }
            Image(painter, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
        }
    }
}

/** Draws [bitmap] unless it was recycled since (the lock erases and recycles every cached photo, SPEC 6.6). */
private class RecycleSafePainter(private val bitmap: Bitmap) : Painter() {
    private val image = bitmap.asImageBitmap()

    override val intrinsicSize: Size = Size(bitmap.width.toFloat(), bitmap.height.toFloat())

    override fun DrawScope.onDraw() {
        if (bitmap.isRecycled) return
        drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}
