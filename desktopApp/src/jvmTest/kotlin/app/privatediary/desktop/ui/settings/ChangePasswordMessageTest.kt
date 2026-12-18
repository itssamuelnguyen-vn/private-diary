package app.privatediary.desktop.ui.settings

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import kotlin.test.Test
import org.junit.Rule

/** 7d-D K19: a wrong old password is said under the old password field, once. */
class ChangePasswordMessageTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `a wrong old password is shown under its field and not again at the end`() {
        rule.setContent {
            SettingsDialog(
                SettingsUiState(
                    open = true,
                    page = SettingsPage.CHANGE_PASSWORD,
                    message = SettingsMessage.WrongPassword,
                ),
                SettingsActions(
                    onDeviceName = {}, onSaveDeviceName = {}, onPage = {}, onChangePassword = { _, _ -> },
                    onEnableWindowsAccount = {}, onDisableWindowsAccount = {}, onTheme = {}, onClose = {},
                ),
            )
        }
        rule.onNodeWithTag(UiTags.OLD_PASSWORD_ERROR).assertTextEquals(S.WRONG_PASSWORD.text)
        rule.onNodeWithTag(UiTags.ERROR).assertDoesNotExist()
    }
}
