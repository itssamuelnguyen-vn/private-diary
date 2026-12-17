package app.privatediary.desktop.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.editableText
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.security.DesktopPasswordPolicy
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.wipe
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
 * A password field with its label above (docs/design/desktop-ui.md section 6): obscured, no copy or cut (secure
 * text field, also while shown), an eye button to show or hide what is typed (hidden again once the field is
 * emptied); Enter runs [onSubmit] (inside a [SecureDialog], Enter is left to the dialog, which confirms on its
 * release only: docs/design/desktop-ui.md section 7). No undo and no redo at all (SPEC 6.6): Ctrl+Z, Ctrl+Y and
 * Ctrl+Shift+Z are swallowed, and any undo history is dropped as soon as it appears, so nothing deleted, by the user
 * or by the app, ever comes back. [focusRequester] lets a screen put the focus here when it opens.
 */
@Composable
fun PasswordInput(
    state: TextFieldState,
    label: String,
    tag: String,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    val inDialog = LocalInDialog.current
    LaunchedEffect(state) {
        // Watches only whether there is history, never the text (no extra String copy of the password).
        snapshotFlow { state.undoState.canUndo || state.undoState.canRedo }
            .collect { hasHistory -> if (hasHistory) state.undoState.clearHistory() }
    }
    LaunchedEffect(state) {
        // Emptied (handed over, or deleted): hide it again.
        snapshotFlow { state.text.isEmpty() }.collect { empty -> if (empty) revealed = false }
    }
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        BasicSecureTextField(
            state = state,
            enabled = enabled,
            textStyle = AppTheme.type.body.copy(color = c.text),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            interactionSource = interaction,
            cursorBrush = SolidColor(c.accent),
            textObfuscationMode = if (revealed) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> focusRequester?.let { m.focusRequester(it) } ?: m }
                .semantics {
                    contentDescription = label
                    // SPEC 9.2: never hand the typed password to accessibility (Narrator, or any other client
                    // of the accessibility bridge): one bullet per character, editing actions kept. Known limit: a
                    // screen-reader user cannot hear back what was typed.
                    editableText = AnnotatedString(ACCESSIBILITY_MASK.repeat(state.text.length))
                }
                .testTag(tag)
                .onPreviewKeyEvent {
                    val down = it.type == KeyEventType.KeyDown
                    val enter = !inDialog && down && isConfirmKey(it.key)
                    if (enter) onSubmit()
                    enter || isUndoOrRedo(it)
                },
            decorator = { inner ->
                FieldFrame(
                    focused = focused,
                    enabled = enabled,
                    trailing = {
                        AppIconButton(
                            icon = if (revealed) AppIcons.EyeOff else AppIcons.Eye,
                            description = if (revealed) S.HIDE_PASSWORD.text else S.SHOW_PASSWORD.text,
                            onClick = { revealed = !revealed },
                            tag = UiTags.reveal(tag),
                            enabled = enabled,
                        )
                    },
                ) { inner() }
            },
        )
    }
}

/** One mask character per typed character, for accessibility (SPEC 9.2). */
private const val ACCESSIBILITY_MASK = "\u2022"

/** Width of the strength word next to the 4 bars (relative to one bar). */
private const val STRENGTH_WORD_WEIGHT = 1.4f

/** Ctrl+Z, Ctrl+Y or Ctrl+Shift+Z, pressed or released. */
private fun isUndoOrRedo(event: KeyEvent): Boolean =
    event.isCtrlPressed && (event.key == Key.Z || event.key == Key.Y)

/** The result of the new-password rule (SPEC 4.1, 5.1, 5.4) for what is typed now. */
class NewPasswordCheck(val verdict: DesktopPasswordPolicy.Verdict, val score: Int, val matches: Boolean) {
    val acceptable: Boolean get() = verdict == DesktopPasswordPolicy.Verdict.OK && matches

    /**
     * Bars of the 4-bar strength meter (docs/design/desktop-ui.md section 7): 0 when nothing is typed, otherwise
     * 1 (weak) to 4 (very strong) from the zxcvbn score; a password the rule refuses never shows more than 2.
     */
    fun bars(typed: Boolean): Int {
        if (!typed) return 0
        val bars = score.coerceIn(1, MAX_BARS)
        return if (verdict == DesktopPasswordPolicy.Verdict.OK) bars else bars.coerceAtMost(REFUSED_MAX_BARS)
    }

    companion object {
        const val MAX_BARS: Int = 4
        const val STRONG_BARS: Int = 3
        private const val REFUSED_MAX_BARS = 2
    }
}

/** Evaluates [password] and its confirmation as the core will (length on NFC code points, zxcvbn ≥ 3). */
fun checkNewPassword(password: CharSequence, confirm: CharSequence, extraWords: List<String>): NewPasswordCheck {
    val verdict = Password.fromChars(password).use { DesktopPasswordPolicy.verdict(it, password, extraWords) }
    val score = DesktopPasswordPolicy.score(password, extraWords)
    return NewPasswordCheck(verdict, score, password.isNotEmpty() && sameSecret(password, confirm))
}

/**
 * Whether two typed secrets are the same, in constant time for a given length (SPEC 6.7: `sodium_memcmp`). The length
 * itself is not secret here: both are on the user's own screen. The UTF-16 copies are wiped.
 */
internal fun sameSecret(a: CharSequence, b: CharSequence): Boolean {
    if (a.length != b.length) return false
    val x = ByteArray(a.length * 2)
    val y = ByteArray(b.length * 2)
    return try {
        for (i in a.indices) {
            x[2 * i] = (a[i].code shr Byte.SIZE_BITS).toByte()
            x[2 * i + 1] = a[i].code.toByte()
            y[2 * i] = (b[i].code shr Byte.SIZE_BITS).toByte()
            y[2 * i + 1] = b[i].code.toByte()
        }
        Sodium.primitives.memcmp(x, y)
    } finally {
        x.wipe()
        y.wipe()
    }
}

/**
 * A new password typed twice, with the 4-bar strength meter and its word, and the reason it is not accepted yet
 * (SPEC 4.1, 5.1, 5.4). [extraWords]: words the password must not lean on (the device name).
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PasswordInput(password, passwordLabel, UiTags.NEW_PASSWORD, onSubmit, enabled = enabled)
        StrengthMeter(check.bars(password.text.isNotEmpty()))
        val hint = when {
            password.text.isEmpty() -> S.PASSWORD_HINT.text
            check.verdict == DesktopPasswordPolicy.Verdict.TOO_SHORT -> S.PASSWORD_TOO_SHORT.text
            check.verdict == DesktopPasswordPolicy.Verdict.TOO_WEAK -> S.PASSWORD_TOO_WEAK.text
            else -> S.PASSWORD_STRONG.text
        }
        Text(
            hint,
            style = AppTheme.type.caption,
            color = AppTheme.colors.muted,
            modifier = Modifier.testTag(UiTags.PASSWORD_HINT),
        )
        PasswordInput(confirm, S.CONFIRM_PASSWORD.text, UiTags.CONFIRM_PASSWORD, onSubmit, enabled = enabled)
        if (confirm.text.isNotEmpty() && !check.matches) {
            ErrorLine(S.PASSWORDS_DIFFER.text, UiTags.PASSWORDS_DIFFER)
        }
    }
}

/** Four bars (`good` filled, `track` empty) and the word for the level: Yếu, Trung bình, Mạnh, Rất mạnh. */
@Composable
fun StrengthMeter(bars: Int) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().testTag(UiTags.STRENGTH_BAR),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(NewPasswordCheck.MAX_BARS) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(if (i < bars) c.good else c.track, RoundedCornerShape(2.dp)),
            )
        }
        val word = when (bars) {
            0 -> ""
            1 -> S.STRENGTH_WEAK.text
            2 -> S.STRENGTH_FAIR.text
            3 -> S.STRENGTH_STRONG.text
            else -> S.STRENGTH_VERY_STRONG.text
        }
        Text(
            word,
            style = AppTheme.type.caption,
            color = if (bars >= NewPasswordCheck.STRONG_BARS) c.goodInk else c.muted,
            modifier = Modifier.weight(STRENGTH_WORD_WEIGHT).testTag(UiTags.STRENGTH_LABEL),
        )
    }
}
