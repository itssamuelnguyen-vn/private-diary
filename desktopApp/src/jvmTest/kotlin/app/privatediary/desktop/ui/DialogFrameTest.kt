package app.privatediary.desktop.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** The dialog frame of docs/design/desktop-ui.md section 7: header, content, footer; Esc = cancel, Enter = main. */
@OptIn(ExperimentalTestApi::class)
class DialogFrameTest {
    @get:Rule
    val rule = createComposeRule()

    private var cancels = 0
    private var confirms = 0
    private var confirmEnabled by mutableStateOf(true)
    private var cancelEnabled by mutableStateOf(true)

    private fun show() = rule.setContent {
        AppTheme(dark = false) {
            SecureDialog(
                tag = TAG,
                icon = AppIcons.Phone,
                title = "Tiêu đề thử",
                description = "Mô tả thử",
                onCancel = { cancels++ },
                cancelEnabled = cancelEnabled,
                onConfirm = { confirms++ },
                confirmEnabled = confirmEnabled,
                footer = { Text("chân") },
            ) { Text("nội dung") }
        }
    }

    private fun press(key: Key) = rule.onNodeWithTag(TAG).performKeyInput { pressKey(key) }

    @Test
    fun `the frame shows the title, the description, the content and the footer`() {
        show()
        for (text in listOf("Tiêu đề thử", "Mô tả thử", "nội dung", "chân")) {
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

    private companion object {
        const val TAG = "dialog_under_test"
    }
}
