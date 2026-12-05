package app.privatediary.desktop.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.theme.ThemeMode
import app.privatediary.desktop.ui.theme.ThemePreferenceStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.cancel
import org.junit.Rule

/** The theme choice in Settings (docs/design/desktop-ui.md section 1): applied at once, stored in ui_settings.json. */
class SettingsThemeTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.close()
    }

    @Test
    fun `choosing dark in Settings applies it and stores it`() {
        val pw = randomPasswordText()
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        rule.onNodeWithTag(UiTags.SETTINGS).performClick()
        app.waitFor(UiTags.SETTINGS_DIALOG)
        rule.onNodeWithTag(UiTags.theme(ThemeMode.DARK.key)).performClick()
        val file = app.desktop.dataDirectory.root.resolve(ThemePreferenceStore.FILE_NAME)
        app.waitUntil { ThemePreferenceStore(file).read() == ThemeMode.DARK }
        assertEquals(ThemeMode.DARK, app.controller.theme.mode.value)
    }
}
