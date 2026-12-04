package app.privatediary.desktop.ui.lock

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.ui.CenteredPanel
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.Heading
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.wipe

/** SPEC 5.5: the data directory is inside OneDrive. Shown on every start; nothing goes on until confirmed. */
@Composable
fun OneDriveWarningScreen(folder: String, onContinue: () -> Unit, onQuit: () -> Unit) {
    CenteredPanel(UiTags.ONEDRIVE_WARNING) {
        Heading(S.ONEDRIVE_TITLE.text)
        Warning(S.ONEDRIVE_BODY.format(folder), UiTags.ONEDRIVE_TEXT)
        Row {
            OutlinedButton(onClick = onQuit, modifier = Modifier.testTag(UiTags.QUIT)) { Text(S.QUIT.text) }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onContinue, modifier = Modifier.testTag(UiTags.CONTINUE)) { Text(S.CONTINUE_ANYWAY.text) }
        }
    }
}

/** A startup problem with nothing to do but read it and quit ([message]). */
@Composable
fun StartupMessageScreen(title: String, message: String, onQuit: () -> Unit) {
    CenteredPanel(UiTags.STARTUP_MESSAGE) {
        Heading(title)
        Text(message)
        Button(onClick = onQuit, modifier = Modifier.testTag(UiTags.QUIT)) { Text(S.QUIT.text) }
    }
}

/** SPEC 6.5 "Không / Có": the outbox has no keyfile; delete only after typing XOÁ / XÓA. */
@Composable
fun KeyMissingScreen(failed: Boolean, onDelete: (String) -> Unit, onQuit: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    CenteredPanel(UiTags.KEY_MISSING) {
        Heading(S.KEY_MISSING_TITLE.text)
        Warning(S.KEY_MISSING_BODY.text, UiTags.KEY_MISSING_TEXT)
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text(S.TYPE_DELETE_TO_CONFIRM.text) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.DELETE_CONFIRMATION),
        )
        if (failed) ErrorLine(S.DELETE_FAILED.text)
        Row {
            OutlinedButton(onClick = onQuit, modifier = Modifier.testTag(UiTags.QUIT)) { Text(S.QUIT.text) }
            Spacer(Modifier.width(12.dp))
            Button(
                onClick = { onDelete(typed) },
                enabled = KeyMissingViewModel.isConfirmation(typed),
                modifier = Modifier.testTag(UiTags.DELETE_AND_START_OVER),
            ) { Text(S.DELETE_AND_START_OVER.text) }
        }
    }
}

/** SPEC 6.5 "Có / Không": right password, no usable outbox. */
@Composable
fun OutboxProblemScreen(
    state: OutboxProblemUiState,
    onDeviceName: (String) -> Unit,
    onCreate: (CharSequence) -> Unit,
    onLockAgain: () -> Unit,
) {
    val password = rememberTextFieldState()
    val submit = {
        onCreate(password.text)
        password.wipe()
    }
    CenteredPanel(UiTags.OUTBOX_PROBLEM) {
        Heading(S.OUTBOX_PROBLEM_TITLE.text)
        val body = when (state.problem) {
            UnlockResult.OutboxFromNewerVersion -> S.OUTBOX_NEWER_BODY
            UnlockResult.OutboxDamaged -> S.OUTBOX_DAMAGED_BODY
            else -> S.OUTBOX_MISSING_BODY
        }
        Warning(body.text, UiTags.OUTBOX_PROBLEM_TEXT)
        if (state.canCreate) {
            OutlinedTextField(
                value = state.deviceName,
                onValueChange = onDeviceName,
                label = { Text(S.DEVICE_NAME.text) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.DEVICE_NAME),
            )
            PasswordInput(password, S.PASSWORD.text, UiTags.PASSWORD, submit, enabled = !state.busy)
        }
        when (state.message) {
            LockMessage.WrongPassword -> ErrorLine(S.WRONG_PASSWORD.text)
            is LockMessage.LockedOut -> ErrorLine(S.LOCKED_OUT_SHORT.text)
            LockMessage.Cancelled -> ErrorLine(S.UNLOCK_CANCELLED.text)
            else -> Unit
        }
        Row {
            OutlinedButton(onClick = onLockAgain, modifier = Modifier.testTag(UiTags.LOCK_AGAIN)) {
                Text(S.LOCK_AGAIN.text)
            }
            if (state.canCreate) {
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = submit,
                    enabled = !state.busy,
                    modifier = Modifier.testTag(UiTags.CREATE_EMPTY_OUTBOX),
                ) { Text(S.CREATE_EMPTY_OUTBOX.text) }
            }
        }
    }
}
