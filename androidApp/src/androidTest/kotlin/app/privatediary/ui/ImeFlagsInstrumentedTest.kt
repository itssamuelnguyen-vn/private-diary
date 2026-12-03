package app.privatediary.ui

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 9.1 (T4): IME_FLAG_NO_PERSONALIZED_LEARNING on every input, password keyboard without suggestions. */
@RunWith(AndroidJUnit4::class)
class ImeFlagsInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    private fun editorInfoOf(tag: String, content: @androidx.compose.runtime.Composable () -> Unit): EditorInfo {
        var hostView: View? = null
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            content()
        }
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
        val info = EditorInfo()
        compose.runOnUiThread { assertNotNull(assertNotNull(hostView).onCreateInputConnection(info)) }
        return info
    }

    private fun assertNoLearning(info: EditorInfo) {
        assertTrue(
            info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0,
            "IME_FLAG_NO_PERSONALIZED_LEARNING missing",
        )
        assertEquals(0, info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT, "auto-correct must be off")
    }

    @Test
    fun passwordFieldUsesAPasswordKeyboardWithoutLearning() {
        val info = editorInfoOf("pw") { PasswordField(remember { TextFieldState() }, label = "pw", tag = "pw") }
        assertNoLearning(info)
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, variation)
    }

    @Test
    fun recoveryKeyFieldHasNoLearningAndNoSuggestions() {
        val info = editorInfoOf("rk") { RecoveryKeyField(remember { TextFieldState() }, label = "rk", tag = "rk") }
        assertNoLearning(info)
        assertTrue(info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
    }
}
