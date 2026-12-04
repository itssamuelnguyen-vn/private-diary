package app.privatediary.desktop.ui.lock

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.CenteredPanel
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.Heading
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.lockoutText
import app.privatediary.desktop.ui.wipe
import kotlinx.coroutines.delay

/**
 * The lock screen (SPEC 4.2 adapted, 5.1 step 4). It shows nothing about the drafts. The password field is wiped
 * (text and undo history) right after it is handed to [onUnlock].
 */
@Composable
fun LockScreen(
    state: LockUiState,
    remainingLockoutMs: () -> Long,
    onUnlock: (CharSequence) -> Unit,
    onWindowsAccount: () -> Unit,
    onDisableWindowsAccount: () -> Unit,
) {
    val password = rememberTextFieldState()
    var remaining by remember { mutableLongStateOf(remainingLockoutMs()) }
    LaunchedEffect(state.message) {
        remaining = remainingLockoutMs()
        while (remaining > 0) {
            delay(COUNTDOWN_TICK_MS)
            remaining = remainingLockoutMs()
        }
    }
    val submit = {
        onUnlock(password.text)
        password.wipe()
    }
    val lockedOut = remaining > 0
    CenteredPanel(UiTags.LOCK_SCREEN) {
        Heading(S.LOCK_TITLE.text)
        PasswordInput(password, S.PASSWORD.text, UiTags.PASSWORD, submit, enabled = !state.busy && !lockedOut)
        when (val m = state.message) {
            LockMessage.WrongPassword -> ErrorLine(S.WRONG_PASSWORD.text)
            is LockMessage.LockedOut -> if (lockedOut) ErrorLine(lockoutText(remaining), UiTags.LOCKOUT)
            is LockMessage.WindowsAccountFailed -> ErrorLine(S.WINDOWS_ACCOUNT_FAILED.format(m.errorCode))
            LockMessage.Cancelled -> ErrorLine(S.UNLOCK_CANCELLED.text)
            null -> Unit
        }
        Row {
            Button(
                onClick = submit,
                enabled = !state.busy && !lockedOut,
                modifier = Modifier.testTag(UiTags.UNLOCK),
            ) { Text(if (state.busy) S.UNLOCKING.text else S.UNLOCK.text) }
            if (state.windowsAccountEnabled) {
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = onWindowsAccount,
                    enabled = !state.busy,
                    modifier = Modifier.testTag(UiTags.UNLOCK_WINDOWS_ACCOUNT),
                ) { Text(S.UNLOCK_WINDOWS_ACCOUNT.text) }
            }
        }
        if (state.windowsAccountEnabled && state.message is LockMessage.WindowsAccountFailed) {
            TextButton(onClick = onDisableWindowsAccount, modifier = Modifier.testTag(UiTags.DISABLE_WINDOWS_ACCOUNT)) {
                Text(S.DISABLE_WINDOWS_ACCOUNT.text)
            }
        }
    }
}

private const val COUNTDOWN_TICK_MS = 1_000L
