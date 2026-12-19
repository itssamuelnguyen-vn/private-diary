package app.privatediary.desktop.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.AppTextField
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.FieldLabel
import app.privatediary.desktop.ui.LinkButton
import app.privatediary.desktop.ui.NewPasswordForm
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.PrimaryButton
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecondaryButton
import app.privatediary.desktop.ui.SecureDialog
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.Warning
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.desktop.ui.lockoutText
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import app.privatediary.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import app.privatediary.desktop.ui.wipe

/**
 * Settings of the unlocked desktop app (SPEC 5.1, 6.5; docs/design/desktop-ui.md sections 1, 7): device name,
 * password, Windows account, light/dark. One dialog frame; the forms for a new password or for turning the Windows
 * account on replace the main page, with "Quay lại" and their own main button.
 */
@Composable
fun SettingsDialog(state: SettingsUiState, actions: SettingsActions, language: LanguageUiState = LanguageUiState()) {
    when (state.page) {
        SettingsPage.MAIN -> SettingsFrame(state, actions, footer = {
            SecondaryButton(S.CLOSE.text, actions.onClose, UiTags.CLOSE, enabled = !state.busy)
        }) { MainPage(state, actions, language) }
        SettingsPage.CHANGE_PASSWORD -> ChangePasswordPage(state, actions)
        SettingsPage.ENABLE_WINDOWS_ACCOUNT -> EnableWindowsPage(state, actions)
    }
}

@Composable
private fun SettingsFrame(
    state: SettingsUiState,
    actions: SettingsActions,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = false,
    footer: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    SecureDialog(
        tag = UiTags.SETTINGS_DIALOG,
        icon = AppIcons.Settings,
        title = S.SETTINGS.text,
        onCancel = actions.onClose,
        cancelEnabled = !state.busy,
        onConfirm = onConfirm,
        confirmEnabled = confirmEnabled,
        footer = footer,
    ) {
        content()
        MessageLine(
            state.message,
            rememberLockout(state.message, actions.remainingLockoutMs),
            onChangePasswordPage = state.page == SettingsPage.CHANGE_PASSWORD,
        )
    }
}

@Composable
private fun MainPage(state: SettingsUiState, actions: SettingsActions, language: LanguageUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(S.DEVICE_NAME.text)
        AppTextField(state.deviceName, actions.onDeviceName, UiTags.DEVICE_NAME, onSubmit = actions.onSaveDeviceName)
        LinkButton(S.SAVE_DEVICE_NAME.text, actions.onSaveDeviceName, UiTags.SAVE_DEVICE_NAME, enabled = !state.busy)
    }
    ThemeChoice(state.theme, actions.onTheme)
    LanguageChoice(language.language, language.changed, actions.onLanguage)
    SecondaryButton(
        S.CHANGE_PASSWORD.text,
        { actions.onPage(SettingsPage.CHANGE_PASSWORD) },
        UiTags.CHANGE_PASSWORD,
        icon = AppIcons.Lock,
    )
    if (state.windowsAccountAvailable) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(
                checked = state.windowsAccountEnabled,
                enabled = !state.busy,
                onCheckedChange = { on ->
                    if (on) actions.onPage(SettingsPage.ENABLE_WINDOWS_ACCOUNT) else actions.onDisableWindowsAccount()
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = AppTheme.colors.accent,
                    checkedThumbColor = AppTheme.colors.onAccent,
                ),
                modifier = Modifier.testTag(UiTags.REMEMBER_ON_WINDOWS),
            )
            Text(S.REMEMBER_ON_WINDOWS.text, style = AppTheme.type.body, color = AppTheme.colors.text)
        }
        Warning(S.REMEMBER_ON_WINDOWS_WARNING.text, UiTags.REMEMBER_WARNING)
    }
}

/** Follow Windows (default), light or dark (docs/design/desktop-ui.md section 1), as three buttons in a group. */
@Composable
private fun ThemeChoice(current: ThemeMode, onTheme: (ThemeMode) -> Unit) {
    val c = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(S.THEME.text)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.side).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (mode in ThemeMode.entries) {
                val selected = current == mode
                val interaction = remember { MutableInteractionSource() }
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .focusOutline(interaction, shape)
                        .clip(shape)
                        .background(if (selected) c.surface else Color.Transparent)
                        .selectable(
                            selected = selected,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { onTheme(mode) },
                        )
                        .padding(vertical = 7.dp)
                        .testTag(UiTags.theme(mode.key)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(themeLabel(mode), style = AppTheme.type.label, color = if (selected) c.text else c.muted)
                }
            }
        }
    }
}

/** Vietnamese (default) or English (docs/design/android-ui.md, Ngôn ngữ D1), applied at the next start. */
@Composable
private fun LanguageChoice(current: String, changed: Boolean, onLanguage: (String) -> Unit) {
    val c = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(S.LANGUAGE.text)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.side).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for ((tag, label) in listOf("vi" to S.LANGUAGE_VI.text, "en" to S.LANGUAGE_EN.text)) {
                val selected = current == tag
                val interaction = remember { MutableInteractionSource() }
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .focusOutline(interaction, shape)
                        .clip(shape)
                        .background(if (selected) c.surface else Color.Transparent)
                        .selectable(
                            selected = selected,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { onLanguage(tag) },
                        )
                        .padding(vertical = 7.dp)
                        .testTag(UiTags.language(tag)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = AppTheme.type.label, color = if (selected) c.text else c.muted)
                }
            }
        }
        if (changed) {
            Text(
                S.LANGUAGE_RESTART.text,
                style = AppTheme.type.small,
                color = c.muted,
                modifier = Modifier.testTag(UiTags.LANGUAGE_RESTART),
            )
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
    val lockedOut = rememberLockout(state.message, actions.remainingLockoutMs) > 0
    val canSubmit = acceptable && old.text.isNotEmpty() && !state.busy && !lockedOut
    val submit = {
        if (canSubmit) {
            actions.onChangePassword(old.text, new.text)
            // 7d-D K19: only the old password is typed again after a mistake; the new one stays until it is saved or
            // the page closes (and the app locks: the page leaves the screen).
            old.wipe()
        }
    }
    LaunchedEffect(state.message) {
        if (state.message == SettingsMessage.Saved) {
            new.wipe()
            confirm.wipe()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            old.wipe()
            new.wipe()
            confirm.wipe()
        }
    }
    SettingsFrame(state, actions, onConfirm = submit, confirmEnabled = canSubmit, footer = {
        SecondaryButton(S.BACK.text, { actions.onPage(SettingsPage.MAIN) }, UiTags.BACK, enabled = !state.busy)
        PrimaryButton(S.CHANGE_PASSWORD.text, submit, UiTags.CHANGE_PASSWORD_CONFIRM, enabled = canSubmit)
    }) {
        PasswordInput(old, S.OLD_PASSWORD.text, UiTags.OLD_PASSWORD, submit, enabled = !state.busy && !lockedOut)
        // 7d-D K19: a wrong old password is said right under its field, not at the end of the dialog.
        if (state.message == SettingsMessage.WrongPassword) {
            ErrorLine(S.WRONG_PASSWORD.text, UiTags.OLD_PASSWORD_ERROR)
        }
        NewPasswordForm(new, confirm, words, submit, enabled = !state.busy && !lockedOut)
    }
}

@Composable
private fun EnableWindowsPage(state: SettingsUiState, actions: SettingsActions) {
    val password = rememberTextFieldState()
    val lockedOut = rememberLockout(state.message, actions.remainingLockoutMs) > 0
    val canSubmit = password.text.isNotEmpty() && !state.busy && !lockedOut
    val submit = {
        if (canSubmit) {
            actions.onEnableWindowsAccount(password.text)
            password.wipe()
        }
    }
    SettingsFrame(state, actions, onConfirm = submit, confirmEnabled = canSubmit, footer = {
        SecondaryButton(S.BACK.text, { actions.onPage(SettingsPage.MAIN) }, UiTags.BACK, enabled = !state.busy)
        PrimaryButton(S.ENABLE.text, submit, UiTags.ENABLE_WINDOWS_ACCOUNT, enabled = canSubmit)
    }) {
        Warning(S.REMEMBER_ON_WINDOWS_WARNING.text, UiTags.REMEMBER_WARNING)
        PasswordInput(password, S.CURRENT_PASSWORD.text, UiTags.PASSWORD, submit, enabled = !state.busy && !lockedOut)
    }
}

@Composable
private fun MessageLine(message: SettingsMessage?, remaining: Long, onChangePasswordPage: Boolean) {
    when (message) {
        SettingsMessage.Saved -> Text(
            S.SAVED.text,
            style = AppTheme.type.small,
            color = AppTheme.colors.goodInk,
            modifier = Modifier.testTag(UiTags.SETTINGS_SAVED),
        )
        // On the change-password page it is shown under the old password field instead.
        SettingsMessage.WrongPassword -> if (!onChangePasswordPage) ErrorLine(S.WRONG_PASSWORD.text)
        is SettingsMessage.LockedOut -> if (remaining > 0) ErrorLine(lockoutText(remaining), UiTags.LOCKOUT)
        SettingsMessage.WeakPassword -> ErrorLine(S.PASSWORD_NOT_ACCEPTED.text)
        SettingsMessage.BadDeviceName -> ErrorLine(S.BAD_DEVICE_NAME.text)
        is SettingsMessage.WindowsAccountFailed -> ErrorLine(S.WINDOWS_ACCOUNT_FAILED.format(message.errorCode))
        SettingsMessage.Failed -> ErrorLine(S.WRITE_FAILED.text)
        SettingsMessage.FileBusy -> ErrorLine(S.COUNTER_FILE_BUSY.text)
        null -> Unit
    }
}

/**
 * The lockout left in ms (0 when none), ticking while it lasts, as on the lock screen (SPEC 4.2, 6.6; review 7e-D
 * L3): the password pages count down and keep their fields and button off until it ends.
 */
@Composable
private fun rememberLockout(message: SettingsMessage?, remainingLockoutMs: () -> Long): Long {
    var remaining by remember { mutableLongStateOf(remainingLockoutMs()) }
    LaunchedEffect(message) {
        remaining = remainingLockoutMs()
        while (remaining > 0) {
            delay(LOCKOUT_TICK_MS)
            remaining = remainingLockoutMs()
        }
    }
    return remaining
}

private const val LOCKOUT_TICK_MS = 250L
