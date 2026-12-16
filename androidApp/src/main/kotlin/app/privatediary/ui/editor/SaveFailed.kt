package app.privatediary.ui.editor

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SecureAlertDialog
import app.privatediary.security.SessionState
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.theme.Diary

/**
 * "Bản khôi phục: ..." in the language of the app, for text that is kept as an entry of its own (SPEC 4.4). Holds the
 * application's context only: it can outlive the screen.
 */
internal fun recoveredTitle(context: Context): (String) -> String {
    val app = context.applicationContext
    return { title ->
        val plain = app.getString(R.string.recovered_title)
        if (title.isBlank()) plain else app.getString(R.string.recovered_title_of, title)
    }
}

/** Once: text became an entry of its own, because its entry had been changed meanwhile (SPEC 4.4). */
@Composable
internal fun RecoveredTextNotice(registry: AutosaveRegistry, state: SessionState) {
    val recovered by registry.recovered.collectAsState()
    if (!recovered || state != SessionState.Unlocked) return
    SecureAlertDialog(
        onDismissRequest = registry::forgetRecovered,
        confirmButton = {
            TextButton(registry::forgetRecovered, Modifier.testTag(UiTags.DIALOG_CONFIRM)) {
                Text(stringResource(R.string.action_understood))
            }
        },
        title = { Text(stringResource(R.string.recovered_notice_title)) },
        text = { Text(stringResource(R.string.recovered_notice)) },
    )
}

/** [text]: "not saved, what you wrote is still here" (SPEC 4.4), shown until a save succeeds. */
@Composable
internal fun SaveFailed(@StringRes text: Int, onRetry: () -> Unit) {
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
