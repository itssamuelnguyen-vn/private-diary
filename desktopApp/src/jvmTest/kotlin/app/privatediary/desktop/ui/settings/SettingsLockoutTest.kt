package app.privatediary.desktop.ui.settings

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.lockoutText
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * Review 7e-D L3 (7d-D K24): after the attempt that starts a lockout, the password pages of the settings count down
 * and keep their fields off, as the lock screen does (SPEC 4.2, 6.6). Under a minute the text gives seconds only.
 */
class SettingsLockoutTest {
    @get:Rule
    val rule = createComposeRule()

    private fun actions(remaining: Long) = SettingsActions(
        onDeviceName = {}, onSaveDeviceName = {}, onPage = {}, onChangePassword = { _, _ -> },
        onEnableWindowsAccount = {}, onDisableWindowsAccount = {}, onTheme = {}, onClose = {},
        remainingLockoutMs = { remaining },
    )

    private fun show(page: SettingsPage) = rule.setContent {
        SettingsDialog(
            SettingsUiState(open = true, page = page, message = SettingsMessage.LockedOut(untilMs = 30_000L)),
            actions(remaining = 30_000L),
        )
    }

    @Test
    fun `change password counts down and keeps its fields off during a lockout`() {
        show(SettingsPage.CHANGE_PASSWORD)
        rule.onNodeWithTag(UiTags.LOCKOUT).assert(hasText(lockoutText(30_000L)))
        rule.onNodeWithTag(UiTags.OLD_PASSWORD).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.CHANGE_PASSWORD_CONFIRM).assertIsNotEnabled()
    }

    @Test
    fun `turning on the Windows account counts down and keeps its field off during a lockout`() {
        show(SettingsPage.ENABLE_WINDOWS_ACCOUNT)
        rule.onNodeWithTag(UiTags.LOCKOUT).assert(hasText(lockoutText(30_000L)))
        rule.onNodeWithTag(UiTags.PASSWORD).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.ENABLE_WINDOWS_ACCOUNT).assertIsNotEnabled()
    }

    @Test
    fun `under a minute the countdown gives seconds only`() {
        assertEquals(S.LOCKED_OUT_SECONDS.format(29L), lockoutText(29_000L))
        assertEquals(S.LOCKED_OUT.format(1L, 30L), lockoutText(90_000L))
    }
}
