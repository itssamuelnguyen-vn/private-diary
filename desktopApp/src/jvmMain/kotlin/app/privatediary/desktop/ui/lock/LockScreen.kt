package app.privatediary.desktop.ui.lock

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.security.AutoLock
import app.privatediary.desktop.ui.AppLogo
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.FooterLine
import app.privatediary.desktop.ui.CenteredPanel
import app.privatediary.desktop.ui.LinkButton
import app.privatediary.desktop.ui.OrDivider
import app.privatediary.desktop.ui.PasswordInput
import app.privatediary.desktop.ui.PrimaryButton
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.ScreenTitle
import app.privatediary.desktop.ui.SecondaryButton
import app.privatediary.desktop.ui.Subtitle
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.lockoutText
import app.privatediary.desktop.ui.wipe
import kotlinx.coroutines.delay

/**
 * The lock screen (SPEC 4.2 adapted, 5.1 step 4; docs/design/desktop-ui.md section 6). It shows nothing about the
 * drafts. The password field has the focus when the screen opens and is wiped (text and undo history) right after
 * it is handed to [onUnlock]. "Open with the Windows account" shows only while that option is on, and only ever acts
 * when clicked.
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
    val focus = remember { FocusRequester() }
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
    FocusWhenTypable(busy = state.busy, lockedOut = lockedOut, focus)
    CenteredPanel(UiTags.LOCK_SCREEN) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppLogo(size = LOGO_SIZE, corner = LOGO_CORNER, shadow = true)
        }
        ScreenTitle(S.APP_TITLE.text)
        Subtitle(S.LOCK_SUBTITLE.text)
        Box(Modifier.height(6.dp))
        PasswordInput(
            password,
            S.PASSWORD.text,
            UiTags.PASSWORD,
            submit,
            enabled = !state.busy && !lockedOut,
            focusRequester = focus,
        )
        when (val m = state.message) {
            LockMessage.WrongPassword -> ErrorLine(S.WRONG_PASSWORD.text)
            is LockMessage.LockedOut -> if (lockedOut) ErrorLine(lockoutText(remaining), UiTags.LOCKOUT)
            is LockMessage.WindowsAccountFailed -> ErrorLine(S.WINDOWS_ACCOUNT_FAILED.format(m.errorCode))
            LockMessage.Cancelled -> ErrorLine(S.UNLOCK_CANCELLED.text)
            LockMessage.FileBusy -> ErrorLine(S.COUNTER_FILE_BUSY.text)
            LockMessage.Failed -> ErrorLine(S.UNLOCK_FAILED.text)
            null -> Unit
        }
        PrimaryButton(
            text = if (state.busy) S.UNLOCKING.text else S.UNLOCK.text,
            onClick = submit,
            tag = UiTags.UNLOCK,
            enabled = !state.busy && !lockedOut,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.windowsAccountEnabled) WindowsAccountUnlock(state, onWindowsAccount, onDisableWindowsAccount)
        Box(Modifier.height(10.dp))
        FooterLine(S.LOCK_FOOTER_AUTOLOCK.format(AutoLock.DEFAULT_IDLE_TIMEOUT_MS / MS_PER_MINUTE))
        FooterLine(S.LOCK_FOOTER_ENCRYPTED.text)
    }
}

/** "hoặc", then the Windows account button (SPEC 5.1: only on a click); after a refusal, the way to turn it off. */
@Composable
private fun ColumnScope.WindowsAccountUnlock(
    state: LockUiState,
    onWindowsAccount: () -> Unit,
    onDisableWindowsAccount: () -> Unit,
) {
    OrDivider(S.OR.text)
    SecondaryButton(
        text = S.UNLOCK_WINDOWS_ACCOUNT.text,
        onClick = onWindowsAccount,
        tag = UiTags.UNLOCK_WINDOWS_ACCOUNT,
        enabled = !state.busy,
        icon = AppIcons.AccountShield,
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.message is LockMessage.WindowsAccountFailed) {
        LinkButton(
            S.DISABLE_WINDOWS_ACCOUNT.text,
            onDisableWindowsAccount,
            UiTags.DISABLE_WINDOWS_ACCOUNT,
            Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

private const val COUNTDOWN_TICK_MS = 1_000L
private const val MS_PER_MINUTE = 60_000L
private val LOGO_SIZE = 76.dp
private val LOGO_CORNER = 20.dp

/**
 * The field gets the focus when the screen opens and again whenever it can be typed into (after a wrong password or
 * the end of a lockout: 7d-D K3), so the user never has to click into it.
 */
@Composable
private fun FocusWhenTypable(busy: Boolean, lockedOut: Boolean, focus: FocusRequester) {
    val typable = !busy && !lockedOut
    LaunchedEffect(typable) { if (typable) focus.requestFocus() }
}
