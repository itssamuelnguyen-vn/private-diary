package app.privatediary.desktop.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * SPEC 9.1, 9.2: the desktop password field never hands its text to accessibility (the semantics that the
 * accessibility bridge reads), revealed or not; one bullet per character instead. Needs Skia: runs on CI while the
 * laptop's Application Control blocks skiko.
 */
class PasswordAccessibilityTest {
    @get:Rule
    val rule = createComposeRule()

    private val state = TextFieldState()

    private fun exposedText(): String {
        val config = rule.onNodeWithTag(FIELD).fetchSemanticsNode().config
        val editable = config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        val text = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
        return editable + "|" + text
    }

    @Test
    fun `the typed password is hidden from accessibility even when shown on screen`() {
        rule.setContent { AppTheme(dark = false) { PasswordInput(state, "Mật khẩu", FIELD, onSubmit = {}) } }
        // TEST FIXTURE ONLY — not a real secret
        rule.onNodeWithTag(FIELD).performTextInput("kiwi-thuyen-gio-den-92")
        rule.waitForIdle()
        assertTrue("kiwi" !in exposedText(), exposedText())
        assertTrue(exposedText().startsWith("\u2022".repeat(22)), exposedText())
        rule.onNodeWithTag(UiTags.reveal(FIELD)).performClick()
        rule.waitForIdle()
        assertTrue("kiwi" !in exposedText(), exposedText())
        assertEquals("kiwi-thuyen-gio-den-92", state.text.toString())
    }

    private companion object {
        const val FIELD = "password_a11y"
    }
}
