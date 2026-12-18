package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import app.privatediary.desktop.randomPasswordText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.cancel
import org.junit.Rule

/** 7d-D K9 (accessibility): Tab leaves the writing field instead of typing a tab character. */
@OptIn(ExperimentalTestApi::class)
class EditorTabTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.close()
    }

    @Test
    fun `Tab in the writing field moves the focus on and types nothing`() {
        val pw = randomPasswordText()
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        val body = rule.onNodeWithTag(UiTags.BODY)
        body.performClick()
        body.performTextInput("chữ")
        body.performKeyInput { pressKey(Key.Tab) }
        rule.waitForIdle()
        assertEquals("chữ", body.editableText())
        body.assertIsNotFocused()
    }
}
