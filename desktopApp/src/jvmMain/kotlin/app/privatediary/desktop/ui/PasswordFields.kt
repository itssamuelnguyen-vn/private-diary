package app.privatediary.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.security.DesktopPasswordPolicy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars

/**
 * Clears a password field after use: its text and its undo history, so Ctrl+Z cannot bring it back (SPEC 6.6). The
 * field is a `String` inside Compose (SPEC 6.6 known limit); it never goes into a view model or saved state.
 */
fun TextFieldState.wipe() {
    clearText()
    undoState.clearHistory()
}

/**
 * A password field: obscured, no copy or cut (secure text field); Enter runs [onSubmit]. No undo and no redo at all
 * (SPEC 6.6): Ctrl+Z, Ctrl+Y and Ctrl+Shift+Z are swallowed, and any undo history is dropped as soon as it appears, so
 * nothing deleted, by the user or by the app, ever comes back.
 */
@Composable
fun PasswordInput(
    state: TextFieldState,
    label: String,
    tag: String,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LaunchedEffect(state) {
        // Watches only whether there is history, never the text (no extra String copy of the password).
        snapshotFlow { state.undoState.canUndo || state.undoState.canRedo }
            .collect { hasHistory -> if (hasHistory) state.undoState.clearHistory() }
    }
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag)
            .onPreviewKeyEvent {
                val down = it.type == KeyEventType.KeyDown
                val enter = down && (it.key == Key.Enter || it.key == Key.NumPadEnter)
                if (enter) onSubmit()
                enter || isUndoOrRedo(it)
            },
    )
}

/** Ctrl+Z, Ctrl+Y or Ctrl+Shift+Z, pressed or released. */
private fun isUndoOrRedo(event: KeyEvent): Boolean =
    event.isCtrlPressed && (event.key == Key.Z || event.key == Key.Y)

/** The result of the new-password rule (SPEC 4.1, 5.1, 5.4) for what is typed now. */
class NewPasswordCheck(val verdict: DesktopPasswordPolicy.Verdict, val score: Int, val matches: Boolean) {
    val acceptable: Boolean get() = verdict == DesktopPasswordPolicy.Verdict.OK && matches
}

/** Evaluates [password] and its confirmation as the core will (length on NFC code points, zxcvbn ≥ 3). */
fun checkNewPassword(password: CharSequence, confirm: CharSequence, extraWords: List<String>): NewPasswordCheck {
    val verdict = Password.fromChars(password).use { DesktopPasswordPolicy.verdict(it, password, extraWords) }
    val score = DesktopPasswordPolicy.score(password, extraWords)
    return NewPasswordCheck(verdict, score, password.isNotEmpty() && password.contentEquals(confirm))
}

/**
 * A new password typed twice, with a strength bar and the reason it is not accepted yet (SPEC 4.1, 5.1, 5.4).
 * [extraWords]: words the password must not lean on (the device name).
 */
@Composable
fun NewPasswordForm(
    password: TextFieldState,
    confirm: TextFieldState,
    extraWords: List<String>,
    onSubmit: () -> Unit,
    enabled: Boolean = true,
    passwordLabel: String = S.NEW_PASSWORD.text,
) {
    val check = remember(password.text, confirm.text, extraWords) {
        checkNewPassword(password.text, confirm.text, extraWords)
    }
    Column {
        PasswordInput(password, passwordLabel, UiTags.NEW_PASSWORD, onSubmit, enabled = enabled)
        LinearProgressIndicator(
            progress = { check.score / DesktopPasswordPolicy.MAX_SCORE.toFloat() },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(UiTags.STRENGTH_BAR),
        )
        val hint = when {
            password.text.isEmpty() -> S.PASSWORD_HINT.text
            check.verdict == DesktopPasswordPolicy.Verdict.TOO_SHORT -> S.PASSWORD_TOO_SHORT.text
            check.verdict == DesktopPasswordPolicy.Verdict.TOO_WEAK -> S.PASSWORD_TOO_WEAK.text
            else -> S.PASSWORD_STRONG.text
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(UiTags.PASSWORD_HINT))
        PasswordInput(confirm, S.CONFIRM_PASSWORD.text, UiTags.CONFIRM_PASSWORD, onSubmit, enabled = enabled)
        if (confirm.text.isNotEmpty() && !check.matches) {
            Text(
                S.PASSWORDS_DIFFER.text,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(UiTags.PASSWORDS_DIFFER),
            )
        }
    }
}
