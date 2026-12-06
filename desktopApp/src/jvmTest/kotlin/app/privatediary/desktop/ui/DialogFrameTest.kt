// KeyEvent(key, type) is the only way to send a raw key event: the test injector refuses a key-down while the key
// is down, so it cannot send the key repeats AWT delivers for a held key.
@file:OptIn(InternalComposeUiApi::class)

package app.privatediary.desktop.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * The dialog frame of docs/design/desktop-ui.md section 7: header, content, footer; Esc = cancel; Enter (or the
 * keypad's Enter) = main button on its release, for a press begun in the dialog (review phase-5c-ui #3); never for an
 * irreversible dialog, which opens with the focus on its cancel button.
 */
@OptIn(ExperimentalTestApi::class)
class DialogFrameTest {
    @get:Rule
    val rule = createComposeRule()

    private var cancels = 0
    private var confirms = 0
    private var confirmEnabled by mutableStateOf(true)
    private var cancelEnabled by mutableStateOf(true)
    private var irreversible by mutableStateOf(false)
    private var withPasswordField = false
    private var dialogShown by mutableStateOf(true)
    private val keys = KeyTracker()

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalKeyTracker provides keys) {
            AppTheme(dark = false) {
                // The screen behind: it feeds the tracker as AppRoot does.
                val screenFocus = remember { FocusRequester() }
                Box(
                    Modifier.size(100.dp).testTag(SCREEN).onPreviewKeyEvent {
                        keys.onEvent(it)
                        false
                    }.focusRequester(screenFocus).focusable(),
                )
                if (dialogShown) TestDialog()
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun TestDialog() {
        val cancelFocus = remember { FocusRequester() }
        val password = rememberTextFieldState()
        SecureDialog(
            tag = TAG,
            icon = AppIcons.Phone,
            title = "Tiêu đề thử",
            description = "Mô tả thử",
            onCancel = { cancels++ },
            cancelEnabled = cancelEnabled,
            onConfirm = { confirms++ },
            confirmEnabled = confirmEnabled,
            irreversible = irreversible,
            cancelFocus = cancelFocus,
            footer = {
                SecondaryButton("Huỷ", { cancels++ }, CANCEL, modifier = Modifier.focusRequester(cancelFocus))
            },
        ) {
            Text("nội dung")
            if (withPasswordField) PasswordInput(password, "Mật khẩu", FIELD, onSubmit = { confirms += 100 })
        }
    }

    private fun press(key: Key, tag: String = TAG) = rule.onNodeWithTag(tag).performKeyInput { pressKey(key) }

    /** One raw key event, as AWT delivers it (a held key repeats its key-down with no key-up in between). */
    private fun send(key: Key, type: KeyEventType, tag: String = TAG) {
        rule.onNodeWithTag(tag).performKeyPress(KeyEvent(key = key, type = type))
        rule.waitForIdle()
    }

    @Test
    fun `the frame shows the title, the description, the content and the footer`() {
        show()
        for (text in listOf("Tiêu đề thử", "Mô tả thử", "nội dung", "Huỷ")) {
            rule.onNodeWithText(text).assertIsDisplayed()
        }
    }

    @Test
    fun `Esc cancels and Enter runs the main button`() {
        show()
        press(Key.Escape)
        press(Key.Enter)
        assertEquals(1 to 1, cancels to confirms)
    }

    @Test
    fun `the keypad's Enter runs the main button like Enter`() {
        show()
        press(Key.NumPadEnter)
        assertEquals(1, confirms)
    }

    @Test
    fun `Enter confirms on its release, never on its key-down`() {
        show()
        send(Key.Enter, KeyEventType.KeyDown)
        assertEquals(0, confirms)
        send(Key.Enter, KeyEventType.KeyUp)
        assertEquals(1, confirms)
    }

    @Test
    fun `key repeats of a held Enter or keypad Enter confirm nothing, the release confirms once`() {
        show()
        for (key in listOf(Key.Enter, Key.NumPadEnter)) {
            confirms = 0
            repeat(REPEATS) { send(key, KeyEventType.KeyDown) }
            assertEquals(0, confirms, "$key held")
            send(key, KeyEventType.KeyUp)
            assertEquals(1, confirms, "$key released")
        }
    }

    @Test
    fun `Enter held on the screen before the dialog appeared never confirms it`() {
        for (key in listOf(Key.Enter, Key.NumPadEnter)) {
            dialogShown = false
            if (key == Key.Enter) show()
            rule.onNodeWithTag(SCREEN).requestFocus()
            send(key, KeyEventType.KeyDown, SCREEN)
            dialogShown = true // e.g. the key-down opened it
            rule.waitForIdle()
            repeat(REPEATS) { send(key, KeyEventType.KeyDown) }
            send(key, KeyEventType.KeyUp)
            assertEquals(0, confirms, "$key held from the screen")
            send(key, KeyEventType.KeyDown)
            send(key, KeyEventType.KeyUp)
            assertEquals(1, confirms, "a fresh $key press after it")
            confirms = 0
        }
    }

    @Test
    fun `Enter does nothing while the main button is disabled`() {
        confirmEnabled = false
        show()
        press(Key.Enter)
        assertEquals(0, confirms)
    }

    @Test
    fun `Esc does nothing while the dialog is busy`() {
        cancelEnabled = false
        show()
        press(Key.Escape)
        assertEquals(0, cancels)
    }

    @Test
    fun `an irreversible dialog starts on its cancel button and Enter never confirms it`() {
        irreversible = true
        show()
        rule.onNodeWithTag(CANCEL).assertIsFocused()
        press(Key.Enter, CANCEL)
        press(Key.NumPadEnter, CANCEL)
        assertEquals(0, confirms)
        assertEquals(2, cancels, "Enter on the focused cancel button cancels")
        rule.onNodeWithTag(TAG).requestFocus()
        press(Key.Enter)
        assertEquals(0, confirms)
    }

    @Test
    fun `Enter on a focused cancel button cancels, it does not run the main button`() {
        show()
        rule.onNodeWithTag(CANCEL).requestFocus()
        press(Key.Enter, CANCEL)
        assertEquals(1 to 0, cancels to confirms)
    }

    @Test
    fun `Enter in a password field of the dialog confirms once, on its release`() {
        withPasswordField = true
        show()
        rule.onNodeWithTag(FIELD).performTextInput("abc")
        send(Key.Enter, KeyEventType.KeyDown, FIELD)
        assertEquals(0, confirms)
        send(Key.Enter, KeyEventType.KeyUp, FIELD)
        assertEquals(1, confirms, "the dialog's main button, not the field's own submit")
    }

    private companion object {
        const val TAG = "dialog_under_test"
        const val SCREEN = "screen_under_test"
        const val CANCEL = "cancel_under_test"
        const val FIELD = "field_under_test"
        const val REPEATS = 5
    }
}
