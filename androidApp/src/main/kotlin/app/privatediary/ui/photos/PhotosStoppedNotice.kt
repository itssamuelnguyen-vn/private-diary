package app.privatediary.ui.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind

/**
 * "Adding photos was stopped by the lock" (phase 3a), once, on the first screen that asks after the unlock. [take]
 * consumes the RAM-only notice of AddPhotos.
 */
@Composable
fun PhotosStoppedNotice(take: () -> Boolean) {
    val show = remember { take() }
    if (show) {
        NoticeBox(stringResource(R.string.photos_stopped_by_lock), NoticeKind.WARNING, tag = UiTags.PHOTOS_STOPPED)
    }
}
