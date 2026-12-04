package app.privatediary.desktop.ui.export

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.NewPasswordForm
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureAlertDialog
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.desktop.ui.wipe
import java.nio.file.Path

/**
 * Export of the Ready drafts (SPEC 5.4): a transfer password typed twice (same rule as the main password), then the
 * target file. Both fields are wiped as soon as they are handed over. After success it offers "mark as sent".
 */
@Composable
fun ExportDialog(
    state: ExportUiState,
    deviceName: String,
    chooseTarget: () -> Path?,
    onExport: (Path, CharSequence) -> Unit,
    onMarkSent: () -> Unit,
    onClose: () -> Unit,
) {
    val password = rememberTextFieldState()
    val confirm = rememberTextFieldState()
    val words = listOf(deviceName)
    val acceptable = checkNewPassword(password.text, confirm.text, words).acceptable
    val submit = {
        val target = if (acceptable && !state.busy) chooseTarget() else null
        if (target != null) {
            onExport(target, password.text)
            password.wipe()
            confirm.wipe()
        }
    }
    val done = state.exportedName != null
    SecureAlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        modifier = Modifier.testTag(UiTags.EXPORT_DIALOG),
        title = { Text(S.EXPORT_TITLE.text) },
        text = {
            Column {
                if (done) {
                    Text(S.EXPORT_DONE.format(state.exportedName.orEmpty()), Modifier.testTag(UiTags.EXPORT_DONE))
                    Warning(S.EXPORT_DONE_HINT.text, UiTags.EXPORT_DONE_HINT)
                } else {
                    Text(S.EXPORT_BODY.format(state.readyCount))
                    Text(S.EXPORT_USB_HINT.text)
                    NewPasswordForm(password, confirm, words, submit, !state.busy, S.TRANSFER_PASSWORD.text)
                }
                state.error?.let { ExportErrorLine(it) }
            }
        },
        confirmButton = {
            ExportConfirmButton(done, state, acceptable, submit, onMarkSent)
        },
        dismissButton = {
            TextButton(onClick = onClose, enabled = !state.busy, modifier = Modifier.testTag(UiTags.CLOSE)) {
                Text(if (done) S.CLOSE.text else S.CANCEL.text)
            }
        },
    )
}

@Composable
private fun ExportErrorLine(error: ExportError) {
    val text = when (error) {
        ExportError.PASSWORD_TOO_SHORT, ExportError.PASSWORD_TOO_WEAK -> S.PASSWORD_NOT_ACCEPTED
        ExportError.NOTHING_READY -> S.NOTHING_READY
        ExportError.TARGET_EXISTS -> S.TARGET_EXISTS
        ExportError.WRITE_FAILED -> S.WRITE_FAILED
    }
    ErrorLine(text.text)
}

@Composable
private fun ExportConfirmButton(
    done: Boolean,
    state: ExportUiState,
    acceptable: Boolean,
    submit: () -> Unit,
    onMarkSent: () -> Unit,
) {
    if (done) {
        Button(onClick = onMarkSent, modifier = Modifier.testTag(UiTags.MARK_SENT_NOW)) { Text(S.MARK_SENT.text) }
    } else {
        Button(
            onClick = submit,
            enabled = acceptable && !state.busy && state.readyCount > 0,
            modifier = Modifier.testTag(UiTags.EXPORT_CONFIRM),
        ) { Text(if (state.busy) S.EXPORTING.text else S.EXPORT_CHOOSE_FILE.text) }
    }
}

/**
 * Step 1 of "mark as sent" (SPEC 5.4): which drafts will be destroyed, which are kept (changed since the export) or
 * already gone, and whether to delete the package file too (only offered while it is unchanged where it was saved).
 */
@Composable
fun MarkSentDialog(
    state: MarkSentUiState,
    onDeletePackage: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    SecureAlertDialog(
        onDismissRequest = { if (!state.busy) onCancel() },
        modifier = Modifier.testTag(UiTags.MARK_SENT_DIALOG),
        title = { Text(S.MARK_SENT_TITLE.text) },
        text = {
            Column {
                Text(S.MARK_SENT_BODY.format(state.toDestroyTitles.size))
                LazyColumn(Modifier.heightIn(max = 160.dp)) {
                    items(state.toDestroyTitles) { Text("• " + it.ifBlank { S.UNTITLED.text }) }
                }
                if (state.changedCount > 0) Text(S.MARK_SENT_CHANGED.format(state.changedCount))
                if (state.goneCount > 0) Text(S.MARK_SENT_GONE.format(state.goneCount))
                if (state.packageName != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = state.deletePackage,
                            onCheckedChange = onDeletePackage,
                            modifier = Modifier.testTag(UiTags.DELETE_PACKAGE),
                        )
                        Text(S.DELETE_PACKAGE.format(state.packageName))
                    }
                }
                Warning(S.MARK_SENT_COPIES.text, UiTags.MARK_SENT_COPIES)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.busy && state.toDestroyTitles.isNotEmpty(),
                modifier = Modifier.testTag(UiTags.MARK_SENT_CONFIRM),
            ) { Text(S.MARK_SENT_CONFIRM.text) }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !state.busy, modifier = Modifier.testTag(UiTags.CANCEL)) {
                Text(S.CANCEL.text)
            }
        },
    )
}
