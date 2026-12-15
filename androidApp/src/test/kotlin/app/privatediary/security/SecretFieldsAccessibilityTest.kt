package app.privatediary.security

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * SPEC 9.1 (T3): what an accessibility service of another app receives from a secret field. A password must never
 * reach it as plain text (phone run 2026-12-14: `uiautomator dump` read the lock screen password). Robolectric drives
 * the same AccessibilityNodeProvider that Android hands to a service.
 */
@RunWith(AndroidJUnit4::class)
class SecretFieldsAccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun turnOnAccessibility() {
        val manager = compose.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
    }

    private fun composeView(root: View): View? = when {
        root.javaClass.name.endsWith("AndroidComposeView") -> root
        root is ViewGroup -> (0 until root.childCount).firstNotNullOfOrNull { composeView(root.getChildAt(it)) }
        else -> null
    }

    /** The node info a screen reader would get for the field with [tag]. */
    private fun nodeInfo(tag: String): AccessibilityNodeInfo {
        val id = compose.onNodeWithTag(tag).fetchSemanticsNode().id
        val view = assertNotNull(composeView(compose.activity.window.decorView))
        val provider = assertNotNull(view.accessibilityNodeProvider, "no accessibility provider")
        return assertNotNull(compose.runOnIdle { provider.createAccessibilityNodeInfo(id) })
    }

    private fun exposed(info: AccessibilityNodeInfo): String =
        listOfNotNull(info.text, info.contentDescription, info.hintText, info.stateDescription).joinToString("|")

    @Test
    fun aPasswordFieldNeverHandsItsTextToAccessibility() {
        lateinit var state: TextFieldState
        compose.setContent {
            state = remember { TextFieldState() }
            Themed { PasswordField(state, "Mật khẩu", UiTags.PASSWORD) }
        }
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.PASSWORD).performTextInput("kiwi-thuyen-gio-den-92")
        compose.waitForIdle()
        val info = nodeInfo(UiTags.PASSWORD)
        assertTrue(info.isPassword, "the node must say it is a password")
        assertFalse(exposed(info).contains("kiwi"), "password text reachable by accessibility: ${exposed(info)}")
        // One bullet per character, so a screen reader can still say how much was typed.
        assertEquals("\u2022".repeat(22), info.text?.toString())
        // Typing through accessibility (the SetText action) still reaches the field.
        compose.runOnIdle { assertEquals("kiwi-thuyen-gio-den-92", state.text.toString()) }
    }

    @Test
    fun theEyeShowsThePasswordOnScreenOnlyNeverToAccessibility() {
        compose.setContent { Themed { PasswordField(remember { TextFieldState() }, "Mật khẩu", UiTags.PASSWORD) } }
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.PASSWORD).performTextInput("kiwi-thuyen-gio-den-92")
        compose.onNodeWithTag(UiTags.PASSWORD + UiTags.PASSWORD_EYE_SUFFIX).performClick()
        compose.waitForIdle()
        assertFalse(exposed(nodeInfo(UiTags.PASSWORD)).contains("kiwi"))
    }

    @Test
    fun aRecoveryKeyInputNeverHandsItsTextToAccessibility() {
        compose.setContent {
            Themed { RecoveryKeyField(remember { TextFieldState() }, "Khoá khôi phục", UiTags.RECOVERY_INPUT) }
        }
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.RECOVERY_INPUT).performTextInput("ABCD EFGH")
        compose.waitForIdle()
        val info = nodeInfo(UiTags.RECOVERY_INPUT)
        assertFalse(exposed(info).contains("ABCD"), "recovery key reachable by accessibility: ${exposed(info)}")
        assertTrue(info.isPassword, "the recovery key node must say it is secret")
    }
}
