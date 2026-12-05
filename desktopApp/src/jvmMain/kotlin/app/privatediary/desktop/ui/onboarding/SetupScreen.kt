package app.privatediary.desktop.ui.onboarding

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.privatediary.desktop.ui.CenteredPanel
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.Heading
import app.privatediary.desktop.ui.NewPasswordForm
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.desktop.ui.wipe

/**
 * First-time setup (SPEC 5.1). The "no recovery key" warning comes first, before the password fields. The Windows
 * account option is OFF by default and, when ticked, says plainly who can then open the app. Both password fields
 * are wiped right after they are handed to [onCreate].
 */
@Composable
fun SetupScreen(
    state: SetupUiState,
    onDeviceName: (String) -> Unit,
    onRememberOnWindows: (Boolean) -> Unit,
    onCreate: (CharSequence, CharSequence) -> Unit,
) {
    val password = rememberTextFieldState()
    val confirm = rememberTextFieldState()
    val words = remember(state.deviceName) { listOf(state.deviceName) }
    val acceptable = remember(password.text, confirm.text, words) {
        checkNewPassword(password.text, confirm.text, words).acceptable
    }
    val submit = {
        if (acceptable && !state.busy) {
            onCreate(password.text, confirm.text)
            password.wipe()
            confirm.wipe()
        }
    }
    CenteredPanel(UiTags.SETUP_SCREEN) {
        Heading(S.SETUP_TITLE.text)
        Warning(S.NO_RECOVERY_KEY_WARNING.text, UiTags.NO_RECOVERY_WARNING)
        OutlinedTextField(
            value = state.deviceName,
            onValueChange = onDeviceName,
            label = { Text(S.DEVICE_NAME.text) },
            supportingText = { Text(S.DEVICE_NAME_HINT.text) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.DEVICE_NAME),
        )
        NewPasswordForm(password, confirm, words, submit, enabled = !state.busy)
        if (state.windowsAccountAvailable) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.rememberOnWindows,
                    onCheckedChange = onRememberOnWindows,
                    enabled = !state.busy,
                    modifier = Modifier.testTag(UiTags.REMEMBER_ON_WINDOWS),
                )
                Text(S.REMEMBER_ON_WINDOWS.text)
            }
            if (state.rememberOnWindows) Warning(S.REMEMBER_ON_WINDOWS_WARNING.text, UiTags.REMEMBER_WARNING)
        }
        when (val e = state.error) {
            SetupError.WeakPassword -> ErrorLine(S.PASSWORD_NOT_ACCEPTED.text)
            SetupError.BadDeviceName -> ErrorLine(S.BAD_DEVICE_NAME.text)
            is SetupError.WindowsAccount -> ErrorLine(S.WINDOWS_ACCOUNT_FAILED.format(e.errorCode))
            SetupError.WriteFailed -> ErrorLine(S.WRITE_FAILED.text)
            null -> Unit
        }
        Button(
            onClick = submit,
            enabled = acceptable && !state.busy,
            modifier = Modifier.testTag(UiTags.CREATE),
        ) { Text(if (state.busy) S.CREATING.text else S.CREATE.text) }
    }
}
