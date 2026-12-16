package app.privatediary.ui.photos

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.photo.PhotoImage
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.IconAction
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
 * a `row`-coloured placeholder while it loads. A damaged or lost photo says so (SPEC 6.4, 6.7); one that could not be
 * loaded this time offers to try again instead, so nobody removes a healthy photo. The words are shown where there is
 * room, and TalkBack hears them exactly once. Not loaded while [visible] is false. The bitmap may be erased and
 * recycled by the lock (PhotoCache.clear): a recycled bitmap is never drawn.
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
    key(photoId, maxEdge) {
        var attempt by remember { mutableIntStateOf(0) }
        val shown = produceState<PhotoImage<Bitmap>?>(null, loader, visible, attempt) {
            value = if (visible) loader.load(photoId, maxEdge) else null
        }.value
        val problem = when (shown) {
            PhotoImage.Damaged -> stringResource(R.string.photo_damaged)
            PhotoImage.NotLoaded -> stringResource(R.string.photo_not_loaded)
            else -> null
        }
        val spoken = listOfNotNull(contentDescription, problem).joinToString(". ")
        val described = if (problem == null) modifier else modifier.semantics { this.contentDescription = spoken }
        Box(described.background(Diary.colors.row), contentAlignment = Alignment.Center) {
            when (shown) {
                is PhotoImage.Ready -> {
                    val painter = remember(shown) { RecycleSafePainter(shown.image) }
                    Image(painter, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
                }
                PhotoImage.Damaged -> PhotoProblem(problem.orEmpty(), UiTags.PHOTO_DAMAGED)
                PhotoImage.NotLoaded -> PhotoProblem(problem.orEmpty(), UiTags.PHOTO_NOT_LOADED) { attempt++ }
                PhotoImage.Gone, null -> Unit
            }
        }
    }
}

/**
 * The warning icon with [text] below it and, with [onRetry], a "try again" button; in a small box the icon alone, which
 * is then the button. [text] is hidden from TalkBack: the photo's own description already says it.
 */
@Composable
private fun PhotoProblem(text: String, tag: String, onRetry: (() -> Unit)? = null) {
    BoxWithConstraints(Modifier.fillMaxSize().testTag(tag), contentAlignment = Alignment.Center) {
        val words = maxWidth >= MIN_WIDTH_FOR_WORDS.dp * LocalDensity.current.fontScale
        when {
            words -> Column(
                Modifier.padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(DiaryIcons.Alert, null, Modifier.size(24.dp), tint = Diary.colors.muted)
                Text(
                    text,
                    Modifier.semantics { hideFromAccessibility() },
                    style = MaterialTheme.typography.labelSmall,
                    color = Diary.colors.muted,
                    textAlign = TextAlign.Center,
                )
                if (onRetry != null) {
                    TextButton(onRetry, Modifier.testTag(UiTags.PHOTO_RETRY)) {
                        Text(stringResource(R.string.photo_retry), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            // At the bottom: the editor's thumbnails have their own button at the top.
            onRetry != null -> Box(Modifier.align(Alignment.BottomStart)) {
                IconAction(DiaryIcons.Redo, stringResource(R.string.photo_retry), onRetry, UiTags.PHOTO_RETRY)
            }
            else -> Icon(DiaryIcons.Alert, null, Modifier.size(24.dp), tint = Diary.colors.muted)
        }
    }
}

/** The narrowest box that shows the words, at the normal font size. */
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
