package app.privatediary.desktop.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.ui.AppTextField
import app.privatediary.desktop.ui.ButtonRow
import app.privatediary.desktop.ui.CenteredPanel
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.FieldLabel
import app.privatediary.desktop.ui.Heading
import app.privatediary.desktop.ui.Paragraph
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.PrimaryButton
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecondaryButton
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.wipe

/** SPEC 5.5: the data directory is inside OneDrive. Shown on every start; nothing goes on until confirmed. */
@Composable
fun OneDriveWarningScreen(folder: String, onContinue: () -> Unit, onQuit: () -> Unit) {
    CenteredPanel(UiTags.ONEDRIVE_WARNING) {
        Heading(S.ONEDRIVE_TITLE.text)
        Warning(S.ONEDRIVE_BODY.format(breakablePath(folder)), UiTags.ONEDRIVE_TEXT)
        ButtonRow(Modifier.fillMaxWidth()) {
            SecondaryButton(S.QUIT.text, onQuit, UiTags.QUIT)
            PrimaryButton(S.CONTINUE_ANYWAY.text, onContinue, UiTags.CONTINUE)
        }
    }
}

/**
 * [path] for a wrapping text: a line may break only after a backslash (zero-width space), never between the drive and
 * its first backslash (word joiner). 7d-D K20: the line broke after "C:".
 */
internal fun breakablePath(path: String): String = buildString {
    for (ch in path) {
        append(ch)
        when (ch) {
            ':' -> append(WORD_JOINER)
            '\\' -> append(ZERO_WIDTH_SPACE)
        }
    }
}

private const val WORD_JOINER = '\u2060'
private const val ZERO_WIDTH_SPACE = '\u200B'

/** A startup problem with nothing to do but read it and quit ([message]). */
@Composable
fun StartupMessageScreen(title: String, message: String, onQuit: () -> Unit) {
    CenteredPanel(UiTags.STARTUP_MESSAGE) {
        Heading(title)
        Paragraph(message)
        ButtonRow(Modifier.fillMaxWidth()) { PrimaryButton(S.QUIT.text, onQuit, UiTags.QUIT) }
    }
}

/** SPEC 6.5 "Không / Có": the outbox has no keyfile; delete only after typing XOÁ / XÓA. */
@Composable
fun KeyMissingScreen(failed: Boolean, onDelete: (String) -> Unit, onQuit: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    CenteredPanel(UiTags.KEY_MISSING) {
        Heading(S.KEY_MISSING_TITLE.text)
        Warning(S.KEY_MISSING_BODY.text, UiTags.KEY_MISSING_TEXT)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(S.TYPE_DELETE_TO_CONFIRM.text)
            AppTextField(typed, { typed = it }, UiTags.DELETE_CONFIRMATION)
        }
        if (failed) ErrorLine(S.DELETE_FAILED.text)
        ButtonRow(Modifier.fillMaxWidth()) {
            SecondaryButton(S.QUIT.text, onQuit, UiTags.QUIT)
            PrimaryButton(
                S.DELETE_AND_START_OVER.text,
                { onDelete(typed) },
                UiTags.DELETE_AND_START_OVER,
                enabled = KeyMissingViewModel.isConfirmation(typed),
            )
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(S.DEVICE_NAME.text)
                AppTextField(state.deviceName, onDeviceName, UiTags.DEVICE_NAME, enabled = !state.busy)
            }
            PasswordInput(password, S.PASSWORD.text, UiTags.PASSWORD, submit, enabled = !state.busy)
        }
        when (state.message) {
            LockMessage.WrongPassword -> ErrorLine(S.WRONG_PASSWORD.text)
            is LockMessage.LockedOut -> ErrorLine(S.LOCKED_OUT_SHORT.text)
            LockMessage.Cancelled -> ErrorLine(S.UNLOCK_CANCELLED.text)
            LockMessage.FileBusy -> ErrorLine(S.COUNTER_FILE_BUSY.text)
            LockMessage.Failed -> ErrorLine(S.UNLOCK_FAILED.text)
            else -> Unit
        }
        ButtonRow(Modifier.fillMaxWidth()) {
            SecondaryButton(S.LOCK_AGAIN.text, onLockAgain, UiTags.LOCK_AGAIN)
            if (state.canCreate) {
                PrimaryButton(S.CREATE_EMPTY_OUTBOX.text, submit, UiTags.CREATE_EMPTY_OUTBOX, enabled = !state.busy)
            }
        }
    }
}
