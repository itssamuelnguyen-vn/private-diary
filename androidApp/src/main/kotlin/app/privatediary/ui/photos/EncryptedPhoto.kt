package app.privatediary.ui.photos

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.photo.PhotoImage
import app.privatediary.ui.UiTags
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import kotlin.math.roundToInt

/** Decoded photos for display (phase 3a): `PhotoImages.load` in the app, a fake in the JVM tests. */
fun interface PhotoLoader {
    /** The photo [photoId] with its long edge at most [maxEdge] px, or why there is none. */
    suspend fun load(photoId: String, maxEdge: Int): PhotoImage<Bitmap>
}

/** Long edges decoded for each use: a timeline thumbnail, the grids, the full-screen viewer (stored photos ≤ 2560). */
object PhotoSizes {
    const val THUMBNAIL = 256
    const val GRID = 512
    const val FULL = 2560
}

/**
 * One encrypted photo, decrypted and decoded in RAM only (no disk cache, SPEC 9.1), drawn into [modifier]'s box over
 * a `row`-coloured placeholder while it loads. A damaged or missing photo says so, in words where there is room and
 * always to TalkBack (SPEC 6.4, 6.7). Not loaded while [visible] is false. The bitmap may be erased and recycled by
 * the lock (PhotoCache.clear): a recycled bitmap is never drawn.
 */
@Composable
fun EncryptedPhoto(
    photoId: String,
    maxEdge: Int,
    loader: PhotoLoader,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    visible: Boolean = true,
) {
    // A tile that moves on to another photo starts empty: produceState alone would keep the one before (review #8).
    val shown = key(photoId, maxEdge) {
        produceState<PhotoImage<Bitmap>?>(null, loader, visible) {
            value = if (visible) loader.load(photoId, maxEdge) else null
        }.value
    }
    val damaged = stringResource(R.string.photo_damaged)
    val described = if (shown == PhotoImage.Damaged) {
        modifier.semantics { this.contentDescription = listOfNotNull(contentDescription, damaged).joinToString(". ") }
    } else {
        modifier
    }
    Box(described.background(Diary.colors.row), contentAlignment = Alignment.Center) {
        when (shown) {
            is PhotoImage.Ready -> {
                val painter = remember(shown) { RecycleSafePainter(shown.image) }
                Image(painter, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
            }
            PhotoImage.Damaged -> DamagedPhoto(damaged)
            PhotoImage.Gone, null -> Unit
        }
    }
}

/** The warning icon, with [text] below it when the box is wide enough. */
@Composable
private fun DamagedPhoto(text: String) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val words = maxWidth >= MIN_WIDTH_FOR_WORDS.dp
        Column(
            Modifier.padding(8.dp).testTag(UiTags.PHOTO_DAMAGED),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(DiaryIcons.Alert, null, Modifier.size(24.dp), tint = Diary.colors.muted)
            if (words) {
                Text(
                    text,
                    style = MaterialTheme.typography.labelSmall,
                    color = Diary.colors.muted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val MIN_WIDTH_FOR_WORDS = 96

/** Draws [bitmap] unless it was recycled since (the lock erases and recycles every cached photo, SPEC 6.6). */
private class RecycleSafePainter(private val bitmap: Bitmap) : Painter() {
    private val image = bitmap.asImageBitmap()

    override val intrinsicSize: Size = Size(bitmap.width.toFloat(), bitmap.height.toFloat())

    override fun DrawScope.onDraw() {
        if (bitmap.isRecycled) return
        drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}
