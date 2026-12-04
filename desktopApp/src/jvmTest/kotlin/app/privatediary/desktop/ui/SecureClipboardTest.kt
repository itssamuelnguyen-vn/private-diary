package app.privatediary.desktop.ui

import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import org.junit.Rule

/**
 * SPEC 5.5, 9.2: a copy or cut in a text field of the app goes through the app clipboard ([SecureClipboard] →
 * [app.privatediary.desktop.security.SensitiveClipboard]: out of clipboard history and cloud, cleared after 60 s),
 * never straight to the system clipboard.
 */
@OptIn(ExperimentalTestApi::class)
class SecureClipboardTest {
    @get:Rule
    val rule = createComposeRule()

    private val sensitive = FakeSensitiveClipboard()

    private fun field(initial: String) {
        rule.setContent {
            CompositionLocalProvider(LocalClipboard provides SecureClipboard(sensitive, Dispatchers.Unconfined)) {
                var text by remember { mutableStateOf(initial) }
                OutlinedTextField(text, { text = it }, Modifier.testTag("field"))
            }
        }
        rule.onNodeWithTag("field").performClick()
    }

    private fun ctrl(keys: List<Key>) =
        rule.onNodeWithTag("field").performKeyInput { withKeyDown(Key.CtrlLeft) { keys.forEach { pressKey(it) } } }

    @Test
    fun `Ctrl+C in a text field copies through the sensitive clipboard`() {
        field("sao chép thử")
        ctrl(listOf(Key.A, Key.C))
        rule.waitUntil(5_000) { sensitive.copies.isNotEmpty() }
        assertEquals(listOf("sao chép thử"), sensitive.copies.toList())
    }

    @Test
    fun `Ctrl+X does the same and empties the field`() {
        field("cắt đi")
        ctrl(listOf(Key.A, Key.X))
        rule.waitUntil(5_000) { sensitive.copies.isNotEmpty() }
        assertEquals(listOf("cắt đi"), sensitive.copies.toList())
        assertEquals("", rule.onNodeWithTag("field").editableText())
    }
}
