package app.privatediary.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.theme.Diary

/** "Not saved, the text is still here" (SPEC 4.4), until a save succeeds. */
@Composable
internal fun SaveFailed(fromBeforeLock: Boolean, onRetry: () -> Unit) {
    val text = if (fromBeforeLock) R.string.editor_unsaved_after_lock else R.string.editor_save_failed
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NoticeBox(stringResource(text), NoticeKind.WARNING, tag = UiTags.EDITOR_SAVE_FAILED)
        TextButton(onRetry, Modifier.align(Alignment.End).testTag(UiTags.EDITOR_SAVE_RETRY)) {
            Text(stringResource(R.string.editor_save_retry))
        }
    }
}

/** Asked when the user leaves while the text cannot be saved. Staying is the safe choice. */
@Composable
internal fun LeaveUnsaved(onLeave: () -> Unit, onStay: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onStay,
        confirmButton = {
            TextButton(onStay, Modifier.testTag(UiTags.EDITOR_STAY)) { Text(stringResource(R.string.editor_stay)) }
        },
        dismissButton = {
            TextButton(onLeave, Modifier.testTag(UiTags.EDITOR_LEAVE_UNSAVED)) {
                Text(stringResource(R.string.editor_leave_unsaved), color = Diary.colors.danger)
            }
        },
        text = { Text(stringResource(R.string.editor_leave_unsaved_ask)) },
    )
}
