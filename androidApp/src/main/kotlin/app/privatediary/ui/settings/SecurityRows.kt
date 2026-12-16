package app.privatediary.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.data.LockSettings
import app.privatediary.domain.Reauthenticated
import app.privatediary.security.SecureAlertDialog
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ChoiceRow
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.components.SettingsSwitch
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import java.io.IOException
import kotlinx.coroutines.launch

private const val MS_PER_SECOND = 1000L

private val TIMEOUT_LABELS = mapOf(
    0 to R.string.lock_time_now,
    30 to R.string.lock_time_30s,
    60 to R.string.lock_time_1m,
    300 to R.string.lock_time_5m,
)

/** How long the app may be in the background before it locks (SPEC 4.15). "At once" says first what it costs. */
@Composable
internal fun LockTimeRow(settings: LockSettings) {
    val chosen by settings.timeoutSec.collectAsState(initial = null)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.settings_lock_time)
    SettingsItem(
        DiaryIcons.Lock,
        title,
        UiTags.SETTINGS_LOCK_TIME,
        { choosing = true },
        supporting = chosen?.let { stringResource(TIMEOUT_LABELS.getValue(it)) }.orEmpty(),
    )
    if (choosing) {
        ChoiceDialog(title, onDismiss = { choosing = false }) {
            LockSettings.TIMEOUTS_SEC.forEach { sec ->
                ChoiceRow(stringResource(TIMEOUT_LABELS.getValue(sec)), sec == chosen, UiTags.LOCK_TIME_PREFIX + sec) {
                    choosing = false
                    warning = sec == 0
                    if (!warning) scope.launchSetting { settings.setTimeoutSec(sec) }
                }
            }
        }
    }
    if (warning) {
        LockAtOnceWarning(
            onChoose = { scope.launchSetting { settings.setTimeoutSec(0) } },
            onClose = { warning = false },
        )
    }
}

/** SPEC 7.3: the app does not stay open for a picker, so with "at once" nothing can be picked. */
@Composable
private fun LockAtOnceWarning(onChoose: () -> Unit, onClose: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onChoose()
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.lock_time_now_choose)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.lock_time_now)) },
        text = { Text(stringResource(R.string.lock_time_now_warning)) },
    )
}

/** "Delete all data after 20 wrong passwords" (SPEC 4.2): the switch leads to the password check, on and off. */
@Composable
internal fun WipeAfterFailuresRow(settings: LockSettings, onChange: () -> Unit) {
    val on by settings.wipeAfterFailures.collectAsState(initial = false)
    SettingsSwitch(
        DiaryIcons.Alert,
        stringResource(R.string.settings_wipe_failures),
        UiTags.SETTINGS_WIPE_FAILURES,
        checked = on,
        enabled = true,
        onChange = onChange,
    )
}

/** Turns it on, after saying what it does, or off; the password either way. */
@Composable
fun WipeAfterFailuresScreen(vm: ReauthViewModel, settings: LockSettings, onDone: () -> Unit) {
    val current by settings.wipeAfterFailures.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    Screen(stringResource(R.string.settings_wipe_failures), onBack = onDone) {
        val on = current ?: return@Screen
        if (on) {
            Text(stringResource(R.string.wipe_failures_off_body))
        } else {
            NoticeBox(stringResource(R.string.wipe_failures_warning), NoticeKind.WARNING)
            Text(stringResource(R.string.wipe_failures_body))
        }
        PasswordCheck(
            vm,
            stringResource(if (on) R.string.wipe_failures_turn_off else R.string.wipe_failures_turn_on),
            danger = !on,
        ) { proof ->
            failed = false
            scope.launch {
                try {
                    settings.setWipeAfterFailures(!on, proof)
                    onDone()
                } catch (expected: IOException) {
                    failed = true
                }
            }
        }
        if (failed) ErrorText(stringResource(R.string.settings_not_saved), UiTags.CHECK_ERROR)
    }
}

/**
 * The current password again, counted like on the lock screen (SPEC 4.2). The typed text becomes a [Password] at once
 * and the field is cleared (SPEC 6.6).
 */
@Composable
internal fun PasswordCheck(
    vm: ReauthViewModel,
    action: String,
    danger: Boolean = false,
    onVerified: (Reauthenticated) -> Unit,
) {
    val password = remember { TextFieldState() }
    val submit = {
        if (password.text.isNotEmpty() && !vm.busy) {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.verify(secret, onVerified)
        }
    }
    PasswordField(
        password,
        stringResource(R.string.change_old),
        UiTags.CHECK_PASSWORD,
        enabled = !vm.busy,
        onKeyboardAction = { submit() },
    )
    PasswordCheckError(vm.wrong, vm.unreadable, vm.lockoutMs)
    if (vm.busy) CircularProgressIndicator()
    Button(
        onClick = submit,
        enabled = !vm.busy && password.text.isNotEmpty(),
        colors = if (danger) {
            ButtonDefaults.buttonColors(containerColor = Diary.colors.danger, contentColor = Diary.colors.onDanger)
        } else {
            ButtonDefaults.buttonColors()
        },
        modifier = Modifier.fillMaxWidth().testTag(UiTags.CHECK_SUBMIT),
    ) { Text(action) }
}

/** Why the password typed in Settings was not accepted. */
@Composable
internal fun PasswordCheckError(wrong: Boolean, unreadable: Boolean, lockoutMs: Long) {
    if (wrong) ErrorText(stringResource(R.string.lock_wrong_password), UiTags.CHECK_ERROR)
    if (unreadable) ErrorText(stringResource(R.string.lock_keyfile_unreadable), UiTags.CHECK_ERROR)
    if (lockoutMs > 0) {
        ErrorText(
            stringResource(R.string.change_locked_out, (lockoutMs + MS_PER_SECOND - 1) / MS_PER_SECOND),
            UiTags.LOCKOUT,
        )
    }
}
