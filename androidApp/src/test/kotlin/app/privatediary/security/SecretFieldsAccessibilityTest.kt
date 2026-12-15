package app.privatediary.security

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.remember
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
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
 * SPEC 9.1 (T3, T4): what accessibility and autofill get from a secret field. A secret must never reach them as plain
 * text (phone run 2026-12-14: `uiautomator dump` read the lock screen password).
 *
 * Two views: the semantics an accessibility tool such as TalkBack reads (bullets, password, sensitive, not
 * autofillable), and what any other service gets through Android's real AccessibilityNodeProvider and events
 * (Robolectric cannot simulate a request from an accessibility tool, so the provider answers as to an ordinary
 * service).
 */
@RunWith(AndroidJUnit4::class)
class SecretFieldsAccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var manager: AccessibilityManager

    @Before
    fun turnOnAccessibility() {
        manager = compose.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
    }

    private fun composeView(root: View): View? = when {
        root.javaClass.name.endsWith("AndroidComposeView") -> root
        root is ViewGroup -> (0 until root.childCount).firstNotNullOfOrNull { composeView(root.getChildAt(it)) }
        else -> null
    }

    /**
     * The node info Android hands to an ordinary (non-tool) accessibility service for the field with [tag]: none at
     * all for a sensitive node, or one without the text.
     */
    private fun nodeInfo(tag: String): AccessibilityNodeInfo? {
        val id = compose.onNodeWithTag(tag).fetchSemanticsNode().id
        val view = assertNotNull(composeView(compose.activity.window.decorView))
        val provider = assertNotNull(view.accessibilityNodeProvider, "no accessibility provider")
        return compose.runOnIdle { provider.createAccessibilityNodeInfo(id) }
    }

    private fun config(tag: String): SemanticsConfiguration = compose.onNodeWithTag(tag).fetchSemanticsNode().config

    private fun exposed(info: AccessibilityNodeInfo?): String = if (info == null) {
        ""
    } else {
        listOfNotNull(info.text, info.contentDescription, info.hintText, info.stateDescription).joinToString("|")
    }

    private fun eventTexts(): String =
        shadowOf(manager).sentAccessibilityEvents.joinToString("|") { e: AccessibilityEvent ->
            e.text.joinToString("") + "/" + e.beforeText
        }

    /** What an accessibility tool reads: bullets only, marked password and sensitive, never autofilled. */
    private fun assertMaskedFor(tag: String, length: Int) {
        val c = config(tag)
        assertEquals(AnnotatedString("\u2022".repeat(length)), c.getOrNull(SemanticsProperties.EditableText))
        assertTrue(SemanticsProperties.Password in c, "the node must say it is a password")
        assertEquals(true, c.getOrNull(SemanticsProperties.IsSensitiveData), "not marked sensitive")
        assertEquals(ContentDataType.None, c.getOrNull(SemanticsProperties.ContentDataType), "autofill could read it")
    }

    private fun showPassword(): TextFieldState {
        lateinit var state: TextFieldState
        compose.setContent {
            state = remember { TextFieldState() }
            Themed { PasswordField(state, "Mật khẩu", UiTags.PASSWORD) }
        }
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.PASSWORD).performTextInput("kiwi-thuyen-gio-den-92")
        compose.mainClock.advanceTimeBy(EVENT_DELAY_MS)
        compose.waitForIdle()
        return state
    }

    @Test
    fun aPasswordFieldShowsAccessibilityToolsOnlyBullets() {
        val state = showPassword()
        assertMaskedFor(UiTags.PASSWORD, 22)
        // Deleting updates the mask.
        compose.onNodeWithTag(UiTags.PASSWORD).performSemanticsAction(SemanticsActions.SetText) {
            it(AnnotatedString("kiwi-thuyen-gio-den"))
        }
        compose.waitForIdle()
        assertMaskedFor(UiTags.PASSWORD, 19)
        // Typing through accessibility's SetText action still reaches the field.
        compose.runOnIdle { assertEquals("kiwi-thuyen-gio-den", state.text.toString()) }
    }

    @Test
    fun anOrdinaryServiceGetsNoTextFromThePasswordNodeOrItsEvents() {
        showPassword()
        val info = nodeInfo(UiTags.PASSWORD)
        // isSensitiveData in effect (review recheck): an ordinary service gets no node, or one marked sensitive.
        assertTrue(info == null || info.isAccessibilityDataSensitive, "the node is not withheld from ordinary services")
        assertFalse(exposed(info).contains("kiwi"), "password text reachable by accessibility: ${exposed(info)}")
        assertFalse(eventTexts().contains("kiwi"), "password text in accessibility events: ${eventTexts()}")
    }

    @Test
    fun theEyeShowsThePasswordOnScreenOnlyNeverToAccessibility() {
        showPassword()
        val eye = UiTags.PASSWORD + UiTags.PASSWORD_EYE_SUFFIX
        val before = config(eye).getOrNull(SemanticsProperties.ContentDescription)
        compose.onNodeWithTag(eye).performClick()
        compose.mainClock.advanceTimeBy(EVENT_DELAY_MS)
        compose.waitForIdle()
        assertTrue(config(eye).getOrNull(SemanticsProperties.ContentDescription) != before, "the eye did not switch")
        assertMaskedFor(UiTags.PASSWORD, 22)
        assertFalse(exposed(nodeInfo(UiTags.PASSWORD)).contains("kiwi"))
        assertFalse(eventTexts().contains("kiwi"), "password text in accessibility events: ${eventTexts()}")
    }

    @Test
    fun aRecoveryKeyInputShowsAccessibilityOnlyBullets() {
        compose.setContent {
            Themed { RecoveryKeyField(remember { TextFieldState() }, "Khoá khôi phục", UiTags.RECOVERY_INPUT) }
        }
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.RECOVERY_INPUT).performTextInput("ABCD EFGH")
        compose.mainClock.advanceTimeBy(EVENT_DELAY_MS)
        compose.waitForIdle()
        assertMaskedFor(UiTags.RECOVERY_INPUT, 9)
        val info = nodeInfo(UiTags.RECOVERY_INPUT)
        assertFalse(exposed(info).contains("ABCD"), "recovery key reachable by accessibility: ${exposed(info)}")
        assertFalse(eventTexts().contains("ABCD"), "recovery key in accessibility events: ${eventTexts()}")
    }

    private companion object {
        /** Compose batches accessibility events for about 100 ms. */
        const val EVENT_DELAY_MS = 500L
    }
}
