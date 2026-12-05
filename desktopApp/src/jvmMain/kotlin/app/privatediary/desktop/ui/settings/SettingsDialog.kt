package app.privatediary.desktop.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.NewPasswordForm
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureAlertDialog
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.desktop.ui.theme.ThemeMode
import app.privatediary.desktop.ui.wipe


/** Settings of the unlocked desktop app: device name, password, Windows account (SPEC 5.1, 6.5). */
@Composable
fun SettingsDialog(state: SettingsUiState, actions: SettingsActions) {
    SecureAlertDialog(
        onDismissRequest = { if (!state.busy) actions.onClose() },
        modifier = Modifier.testTag(UiTags.SETTINGS_DIALOG),
        title = { Text(S.SETTINGS.text) },
        text = {
            Column {
                when (state.page) {
                    SettingsPage.MAIN -> MainPage(state, actions)
                    SettingsPage.CHANGE_PASSWORD -> ChangePasswordPage(state, actions)
                    SettingsPage.ENABLE_WINDOWS_ACCOUNT -> EnableWindowsPage(state, actions)
                }
                MessageLine(state.message)
            }
        },
        confirmButton = {
            TextButton(onClick = actions.onClose, enabled = !state.busy, modifier = Modifier.testTag(UiTags.CLOSE)) {
                Text(S.CLOSE.text)
            }
        },
    )
}

@Composable
private fun MainPage(state: SettingsUiState, actions: SettingsActions) {
    OutlinedTextField(
        value = state.deviceName,
        onValueChange = actions.onDeviceName,
        label = { Text(S.DEVICE_NAME.text) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.DEVICE_NAME),
    )
    TextButton(onClick = actions.onSaveDeviceName, enabled = !state.busy) { Text(S.SAVE_DEVICE_NAME.text) }
    OutlinedButton(
        onClick = { actions.onPage(SettingsPage.CHANGE_PASSWORD) },
        modifier = Modifier.testTag(UiTags.CHANGE_PASSWORD),
    ) { Text(S.CHANGE_PASSWORD.text) }
    if (state.windowsAccountAvailable) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = state.windowsAccountEnabled,
                enabled = !state.busy,
                onCheckedChange = { on ->
                    if (on) actions.onPage(SettingsPage.ENABLE_WINDOWS_ACCOUNT) else actions.onDisableWindowsAccount()
                },
                modifier = Modifier.testTag(UiTags.REMEMBER_ON_WINDOWS),
            )
            Text(S.REMEMBER_ON_WINDOWS.text)
        }
        Warning(S.REMEMBER_ON_WINDOWS_WARNING.text, UiTags.REMEMBER_WARNING)
    }
    ThemeChoice(state.theme, actions.onTheme)
}

/** Follow Windows (default), light or dark (docs/design/desktop-ui.md section 1). */
@Composable
private fun ThemeChoice(current: ThemeMode, onTheme: (ThemeMode) -> Unit) {
    Text(S.THEME.text)
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (mode in ThemeMode.entries) {
            RadioButton(
                selected = current == mode,
                onClick = { onTheme(mode) },
                modifier = Modifier.testTag(UiTags.theme(mode.key)),
            )
            Text(themeLabel(mode))
        }
    }
}

private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> S.THEME_SYSTEM.text
    ThemeMode.LIGHT -> S.THEME_LIGHT.text
    ThemeMode.DARK -> S.THEME_DARK.text
}

@Composable
private fun ChangePasswordPage(state: SettingsUiState, actions: SettingsActions) {
    val old = rememberTextFieldState()
    val new = rememberTextFieldState()
    val confirm = rememberTextFieldState()
    val words = listOf(state.deviceName)
    val acceptable = checkNewPassword(new.text, confirm.text, words).acceptable
    val submit = {
        if (acceptable && old.text.isNotEmpty() && !state.busy) {
            actions.onChangePassword(old.text, new.text)
            old.wipe()
            new.wipe()
            confirm.wipe()
        }
    }
    PasswordInput(old, S.OLD_PASSWORD.text, UiTags.OLD_PASSWORD, submit, enabled = !state.busy)
    NewPasswordForm(new, confirm, words, submit, enabled = !state.busy)
    Row {
        TextButton(onClick = { actions.onPage(SettingsPage.MAIN) }) { Text(S.BACK.text) }
        Button(
            onClick = submit,
            enabled = acceptable && old.text.isNotEmpty() && !state.busy,
            modifier = Modifier.testTag(UiTags.CHANGE_PASSWORD_CONFIRM),
        ) { Text(S.CHANGE_PASSWORD.text) }
    }
}

@Composable
private fun EnableWindowsPage(state: SettingsUiState, actions: SettingsActions) {
    val password = rememberTextFieldState()
    val submit = {
        if (password.text.isNotEmpty() && !state.busy) {
            actions.onEnableWindowsAccount(password.text)
            password.wipe()
        }
    }
    Warning(S.REMEMBER_ON_WINDOWS_WARNING.text, UiTags.REMEMBER_WARNING)
    PasswordInput(password, S.CURRENT_PASSWORD.text, UiTags.PASSWORD, submit, enabled = !state.busy)
    Row {
        TextButton(onClick = { actions.onPage(SettingsPage.MAIN) }) { Text(S.BACK.text) }
        Button(onClick = submit, enabled = !state.busy, modifier = Modifier.testTag(UiTags.ENABLE_WINDOWS_ACCOUNT)) {
            Text(S.ENABLE.text)
        }
    }
}

@Composable
private fun MessageLine(message: SettingsMessage?) {
    when (message) {
        SettingsMessage.Saved -> Text(S.SAVED.text, Modifier.testTag(UiTags.SETTINGS_SAVED))
        SettingsMessage.WrongPassword -> ErrorLine(S.WRONG_PASSWORD.text)
        SettingsMessage.LockedOut -> ErrorLine(S.LOCKED_OUT_SHORT.text)
        SettingsMessage.WeakPassword -> ErrorLine(S.PASSWORD_NOT_ACCEPTED.text)
        SettingsMessage.BadDeviceName -> ErrorLine(S.BAD_DEVICE_NAME.text)
        is SettingsMessage.WindowsAccountFailed -> ErrorLine(S.WINDOWS_ACCOUNT_FAILED.format(message.errorCode))
        SettingsMessage.Failed -> ErrorLine(S.WRITE_FAILED.text)
        null -> Unit
    }
}
