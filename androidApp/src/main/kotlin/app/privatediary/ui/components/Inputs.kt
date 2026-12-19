package app.privatediary.ui.components

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.theme.DiaryIcons
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.fillableData
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * SPEC 9.1 (T4): adds `IME_FLAG_NO_PERSONALIZED_LEARNING` to every text input below, so the keyboard neither learns
 * nor syncs what is typed (Gboard shows its incognito icon). With [noSuggestions] the field also asks for no
 * suggestion strip (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoPersonalizedLearning(noSuggestions: Boolean = false, content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val modified = object : PlatformTextInputMethodRequest {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                    val connection = request.createInputConnection(outAttributes)
                    outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    if (noSuggestions) {
                        val withoutAutoCorrect = outAttributes.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT.inv()
                        outAttributes.inputType = withoutAutoCorrect or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    }
                    return connection
                }
            }
            nextHandler.startInputMethod(modified)
        },
        content = content,
    )
}

/**
 * Password input (SPEC 9.1): masked, password keyboard without suggestions or auto-correct, no learning.
 * [state] must come from [rememberSecretFieldState], never `rememberTextFieldState()`/saveable state: the typed
 * password must not end up in the saved instance state (SPEC 6.6), and it is wiped when the app leaves the screen.
 */
@Composable
fun PasswordField(
    state: TextFieldState,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    // The eye shows the typed password on screen only (docs/design/android-ui.md section 5.1); it is never copied,
    // saved or announced differently. Hidden again whenever the field leaves the screen, and when the app does
    // (review 7e-A P1).
    var visible by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { visible = false }
    NoPersonalizedLearning(noSuggestions = true) {
        OutlinedSecureTextField(
            state = state,
            modifier = modifier.fillMaxWidth().testTag(tag).secretForAccessibility(state),
            enabled = enabled,
            label = { Text(label) },
            textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            trailingIcon = {
                IconAction(
                    if (visible) DiaryIcons.EyeOff else DiaryIcons.Eye,
                    stringResource(if (visible) R.string.password_hide else R.string.password_show),
                    { visible = !visible },
                    tag + UiTags.PASSWORD_EYE_SUFFIX,
                )
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = imeAction,
            ),
            onKeyboardAction = onKeyboardAction,
        )
    }
}

/**
 * Recovery key input (SPEC 6.2): capitals, monospace, no suggestions, no learning, never saved state ([state] comes
 * from [rememberSecretFieldState]).
 *
 * Review finding 5: a secure text field with visible text. The characters are shown (the user compares them with
 * the paper copy), but Cut and Copy are disabled, in the menu and on a hardware keyboard, so the key never reaches
 * the clipboard (SPEC 9.1). Paste still works. A secure field is single-line; the text scrolls horizontally.
 */
@Composable
fun RecoveryKeyField(
    state: TextFieldState,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    NoPersonalizedLearning(noSuggestions = true) {
        OutlinedSecureTextField(
            state = state,
            modifier = modifier.fillMaxWidth().testTag(tag).secretForAccessibility(state),
            enabled = enabled,
            label = { Text(label) },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace),
            textObfuscationMode = TextObfuscationMode.Visible,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
            onKeyboardAction = onKeyboardAction,
        )
    }
}

/**
 * Diary text input (SPEC 4.4, 9.1): no keyboard learning (Gboard incognito), suggestions allowed. [state] must come
 * from `remember { TextFieldState() }` or a ViewModel, never saveable state: the content lives in the database.
 */
@Composable
fun ContentTextField(
    state: TextFieldState,
    tag: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = false,
    textStyle: TextStyle = TextStyle.Default,
    imeAction: ImeAction = ImeAction.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    plain: Boolean = false,
) {
    val lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine()
    val keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction)
    NoPersonalizedLearning {
        if (plain) {
            // The editor's title and body (docs/design/android-ui.md section 5.5): no border, the page is the field.
            TextField(
                state = state,
                modifier = modifier.testTag(tag).semantics { noValueForAutofill() },
                placeholder = placeholder?.let { { Text(it, style = textStyle) } },
                textStyle = textStyle,
                lineLimits = lineLimits,
                keyboardOptions = keyboard,
                onKeyboardAction = onKeyboardAction,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
        } else {
            OutlinedTextField(
                state = state,
                modifier = modifier.testTag(tag).semantics { noValueForAutofill() },
                label = label?.let { { Text(it) } },
                placeholder = placeholder?.let { { Text(it) } },
                textStyle = textStyle,
                lineLimits = lineLimits,
                keyboardOptions = keyboard,
                onKeyboardAction = onKeyboardAction,
            )
        }
    }
}

/** One mask character per typed character: what accessibility gets instead of a secret (SPEC 9.1). */
private const val ACCESSIBILITY_MASK = "\u2022"

/**
 * SPEC 9.1 (T3, T4): a secret field never hands its text to accessibility or autofill. Compose (1.13) copies the
 * typed text of a secure field into the node an accessibility service reads, marked only as "password"; any service
 * of another app could read it (phone run 2026-12-14, `uiautomator dump`). This replaces it with one bullet per
 * character, as Android's own password fields do; editing actions stay, so TalkBack users can still type and delete.
 * Known limit: a screen-reader user cannot hear back what was typed (the recovery key included). Use only through
 * [PasswordField] and [RecoveryKeyField] (`SecureFieldsOnlyThroughWrappersTest`).
 */
private fun Modifier.secretForAccessibility(state: TextFieldState): Modifier = semantics {
    // Also on the recovery key input, whose text is visible on screen: accessibility services must still treat it
    // as a secret (no caching, no announcing it as text).
    password()
    editableText = AnnotatedString(ACCESSIBILITY_MASK.repeat(state.text.length))
    // Android 14+: a service that is not an accessibility tool (automation, "password manager" services) gets an
    // empty node and marked events; TalkBack, a tool, still works (review fix-password-a11y-exposure #3).
    isSensitiveData = true
    // Compose's own autofill reads the unmasked input: this field is never offered to an autofill service, whatever
    // the window flags do for Compose's virtual nodes (review #4; the window also excludes autofill, SPEC 9.1).
    noValueForAutofill()
}

/**
 * SPEC 9.1 (T3): the fields of this file are no autofill fields and have no value for one, in any window and for any
 * request. (What Material draws itself, the typed date of a date picker, does not come through here.)
 */
private fun SemanticsPropertyReceiver.noValueForAutofill() {
    contentDataType = ContentDataType.None
    FillableData.createFromText("")?.let { fillableData = it }
}

/**
 * Empties a secret input for good (review finding 4, SPEC 6.6). `clearText()` alone records the clear as an
 * undoable edit, so Ctrl+Z (hardware keyboard or an IME undo key) would bring the secret back; the undo history is
 * dropped as well.
 */
fun TextFieldState.clearSecret() {
    clearText()
    undoState.clearHistory()
}
