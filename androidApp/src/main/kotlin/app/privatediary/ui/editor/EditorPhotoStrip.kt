package app.privatediary.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.PhotoSizing
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.photos.EncryptedPhoto
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.photos.PhotoSizes
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons

private const val THUMB_DP = 88

/**
 * The photos of the entry in the editor (SPEC 4.4, docs/design/android-ui.md section 5.5): "3/20 ảnh", a row of
 * thumbnails decoded in RAM, each with a remove button (asks first), the progress while adding and what the last
 * add could not do. A list that could not be read says so and offers to try again, never "0/20". Nothing when the
 * entry has no photo and nothing is happening.
 */
@Composable
internal fun EditorPhotoStrip(photos: EditorPhotos, loader: PhotoLoader, onRemove: (String) -> Unit) {
    val list = photos.list
    val report = photos.report?.let { reportLines(it) }.orEmpty() +
        if (photos.removeFailed) listOf(stringResource(R.string.editor_photo_remove_failed)) else emptyList()
    val problem = photos.listFailed || report.isNotEmpty()
    if (list.isEmpty() && !photos.adding && !problem) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Status(photos)
        if (photos.listFailed) ListFailed(photos::retryList)
        if (list.isNotEmpty()) {
            // Lazy: only the thumbnails on screen are decoded.
            LazyRow(
                Modifier.testTag(UiTags.EDITOR_PHOTO_STRIP),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(list, key = { _, photo -> photo.id }) { index, photo ->
                    Thumbnail(photo.id, index, loader, onRemove)
                }
            }
        }
        if (report.isNotEmpty()) Report(report, photos::dismissReport)
    }
}

/** "3/20 ảnh", unless the list could not be read, and the progress while adding. */
@Composable
private fun Status(photos: EditorPhotos) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!photos.listFailed) {
            Text(
                // The quantity is the limit (20): "photos" agrees with it, not with the count before the slash.
                pluralStringResource(
                    R.plurals.editor_photos_count,
                    PhotoSizing.MAX_PER_ENTRY,
                    photos.list.size,
                    PhotoSizing.MAX_PER_ENTRY,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = Diary.colors.muted,
                modifier = Modifier.testTag(UiTags.EDITOR_PHOTO_COUNT),
            )
        }
        if (photos.adding) {
            CircularProgressIndicator(Modifier.size(16.dp).testTag(UiTags.EDITOR_PHOTO_ADDING), strokeWidth = 2.dp)
            Text(
                stringResource(R.string.editor_photos_adding),
                style = MaterialTheme.typography.labelSmall,
                color = Diary.colors.muted,
            )
        }
    }
}

@Composable
private fun ListFailed(onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NoticeBox(
            stringResource(R.string.editor_photos_list_failed),
            NoticeKind.WARNING,
            tag = UiTags.EDITOR_PHOTOS_LIST_FAILED,
        )
        TextButton(onRetry, Modifier.align(Alignment.End).testTag(UiTags.EDITOR_PHOTOS_LIST_RETRY)) {
            Text(stringResource(R.string.photo_retry))
        }
    }
}

@Composable
private fun Thumbnail(photoId: String, index: Int, loader: PhotoLoader, onRemove: (String) -> Unit) {
    Box(Modifier.size(THUMB_DP.dp)) {
        EncryptedPhoto(
            photoId,
            PhotoSizes.THUMBNAIL,
            loader,
            stringResource(R.string.photo_description, index + 1),
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).testTag(UiTags.EDITOR_PHOTO_PREFIX + index),
        )
        Surface(
            color = Diary.colors.surface.copy(alpha = SCRIM_ALPHA),
            shape = CircleShape,
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            IconAction(
                DiaryIcons.Close,
                stringResource(R.string.editor_photo_remove, index + 1),
                { onRemove(photoId) },
                UiTags.EDITOR_PHOTO_REMOVE_PREFIX + index,
            )
        }
    }
}

private const val SCRIM_ALPHA = 0.85f

@Composable
private fun Report(lines: List<String>, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NoticeBox(lines.joinToString("\n"), NoticeKind.WARNING, tag = UiTags.EDITOR_PHOTO_REPORT)
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.action_understood))
        }
    }
}

/** What the last add could not do, one line per reason; empty when everything was added. */
@Composable
private fun reportLines(result: AddPhotos.Result): List<String> = when (result) {
    is AddPhotos.Result.Done -> listOfNotNull(
        result.notImages.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.editor_photos_not_images, it, it) },
        result.tooLarge.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.editor_photos_too_large, it, it) },
        result.overLimit.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.editor_photos_over_limit, it, it) },
    )
    is AddPhotos.Result.EntryGone -> listOf(stringResource(R.string.editor_photos_entry_gone))
    is AddPhotos.Result.Failed -> listOf(stringResource(R.string.editor_photos_failed))
    // The lock drops this screen; the notice is shown after the unlock (PhotosStoppedNotice).
    is AddPhotos.Result.Stopped -> emptyList()
}

/** "Remove photo [number]?" (SPEC 3.4: it is deleted for good), the confirm button in `danger`. */
@Composable
internal fun RemovePhotoDialog(number: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = Diary.colors.danger),
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.editor_photo_remove_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        icon = { Icon(DiaryIcons.Delete, contentDescription = null, tint = Diary.colors.danger) },
        text = { Text(stringResource(R.string.editor_photo_remove_confirm, number)) },
    )
}
