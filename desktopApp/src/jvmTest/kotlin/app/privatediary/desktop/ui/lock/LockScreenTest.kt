package app.privatediary.desktop.ui.lock

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.ui.FakeSensitiveClipboard
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureClipboard
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.editableText
import app.privatediary.desktop.ui.masked
import app.privatediary.desktop.ui.theme.AppColors
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.Rule

/**
 * The lock screen of docs/design/desktop-ui.md section 6: "Mở bằng tài khoản Windows" only while DPAPI is on and only
 * on a click, the eye of the password field (copy still blocked), the focus on open, the theme's background.
 */
@OptIn(ExperimentalTestApi::class)
class LockScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val sensitive = FakeSensitiveClipboard()
    private var windowsClicks = 0

    private fun lock(state: LockUiState, dark: Boolean = false) = rule.setContent {
        CompositionLocalProvider(LocalClipboard provides SecureClipboard(sensitive, Dispatchers.Unconfined)) {
            AppTheme(dark) { LockScreen(state, { 0 }, {}, { windowsClicks++ }, {}) }
        }
    }

    @Test
    fun `with DPAPI on the Windows account button shows under the divider and acts only when clicked`() {
        lock(LockUiState(windowsAccountEnabled = true))
        rule.onNodeWithTag(UiTags.UNLOCK_WINDOWS_ACCOUNT)
            .assertIsDisplayed()
            .assert(hasText(S.UNLOCK_WINDOWS_ACCOUNT.text))
        rule.onAllNodes(hasText(S.OR.text)).assertCountEquals(1)
        rule.waitForIdle()
        assertEquals(0, windowsClicks, "the Windows account must never open the app by itself")
        rule.onNodeWithTag(UiTags.UNLOCK_WINDOWS_ACCOUNT).performClick()
        assertEquals(1, windowsClicks)
    }

    @Test
    fun `with DPAPI off there is neither the Windows account button nor the divider`() {
        lock(LockUiState(windowsAccountEnabled = false))
        rule.onAllNodes(hasTestTag(UiTags.UNLOCK_WINDOWS_ACCOUNT)).assertCountEquals(0)
        rule.onAllNodes(hasText(S.OR.text)).assertCountEquals(0)
        rule.onNodeWithTag(UiTags.UNLOCK).assertIsDisplayed()
    }

    @Test
    fun `turning DPAPI off removes the button at once`() {
        var state by mutableStateOf(LockUiState(windowsAccountEnabled = true))
        rule.setContent { LockScreen(state, { 0 }, {}, { windowsClicks++ }, {}) }
        rule.onNodeWithTag(UiTags.UNLOCK_WINDOWS_ACCOUNT).assertIsDisplayed()
        state = state.copy(windowsAccountEnabled = false)
        rule.onAllNodes(hasTestTag(UiTags.UNLOCK_WINDOWS_ACCOUNT)).assertCountEquals(0)
    }

    @Test
    fun `the password field has the focus when the screen opens`() {
        lock(LockUiState())
        rule.onNodeWithTag(UiTags.PASSWORD).assertIsFocused()
    }

    @Test
    fun `the eye shows and hides the password and copying stays blocked while it is shown`() {
        lock(LockUiState())
        val field = rule.onNodeWithTag(UiTags.PASSWORD)
        // TEST FIXTURE ONLY — not a real secret
        field.performTextInput("mật khẩu thử")
        val eye = rule.onNodeWithTag(UiTags.reveal(UiTags.PASSWORD))
        eye.assert(hasContentDescription(S.SHOW_PASSWORD.text)).performClick()
        eye.assert(hasContentDescription(S.HIDE_PASSWORD.text))
        field.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A); pressKey(Key.C) } }
        field.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.X) } }
        rule.waitForIdle()
        assertTrue(sensitive.copies.isEmpty(), "a password field copied its text")
        // Still all there, and still hidden from accessibility while shown on screen (SPEC 9.1).
        assertEquals(masked("mật khẩu thử"), field.editableText())
        eye.performClick()
        eye.assert(hasContentDescription(S.SHOW_PASSWORD.text))
    }

    @Test
    fun `the background is the theme's bg in light and in dark`() {
        var dark by mutableStateOf(false)
        rule.setContent { AppTheme(dark) { LockScreen(LockUiState(), { 0 }, {}, {}, {}) } }
        fun corner() = rule.onNodeWithTag(UiTags.LOCK_SCREEN).captureToImage().toPixelMap()[2, 2]
        assertEquals(AppColors.Light.bg, corner())
        dark = true
        assertEquals(AppColors.Dark.bg, corner())
    }
}
