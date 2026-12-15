package app.privatediary.ui.photos

import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.PhotoInfo
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.theme.Diary

private const val MAX_ZOOM = 5f

/**
 * Full-screen photos of one entry (SPEC 4.5: tap to see large, swipe to move on; phase 3a): a pager starting at
 * [startIndex], pinch to zoom and pan a zoomed photo. While a photo is not zoomed one-finger drags go to the pager.
 */
@Composable
fun PhotoViewerScreen(vm: PhotoViewerViewModel, startIndex: Int, loader: PhotoLoader, onBack: () -> Unit) {
    val photos = vm.list
    Scaffold(
        modifier = Modifier.testTag(UiTags.VIEWER_SCREEN),
        topBar = { DiaryTopBar(stringResource(R.string.viewer_title), onBack = onBack) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            if (!photos.isNullOrEmpty()) Pages(photos, startIndex.coerceIn(0, photos.lastIndex), loader)
        }
    }
}

@Composable
private fun Pages(photos: List<PhotoInfo>, start: Int, loader: PhotoLoader) {
    val pager = rememberPagerState(initialPage = start) { photos.size }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos[it].id }) { page ->
            ZoomablePhoto(photos[page], page, loader)
        }
        Text(
            stringResource(R.string.viewer_counter, pager.currentPage + 1, photos.size),
            style = MaterialTheme.typography.labelLarge,
            color = Diary.colors.muted,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).testTag(UiTags.VIEWER_COUNTER),
        )
    }
}

@Composable
private fun ZoomablePhoto(photo: PhotoInfo, index: Int, loader: PhotoLoader) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    EncryptedPhoto(
        photo.id,
        PhotoSizes.FULL,
        loader,
        stringResource(R.string.photo_description, index + 1),
        Modifier.fillMaxSize()
            .transformable(state, canPan = { scale > 1f })
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .testTag(UiTags.VIEWER_PAGE_PREFIX + index),
        contentScale = ContentScale.Fit,
    )
}
