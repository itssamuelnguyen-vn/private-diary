package app.privatediary.security

import android.app.Activity
import android.app.assist.AssistStructure
import android.service.autofill.FillRequest
import android.view.autofill.AutofillManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 9.1 (T3): what an autofill service gets from the fields of the app. Android's own code builds the structure it
 * would send ([AssistStructure] for autofill), from the real wrappers, in a window set up like MainActivity's and in a
 * dialog. The same on the phone, with a service that really receives it: `AutofillExposureInstrumentedTest`.
 */
@RunWith(AndroidJUnit4::class)
class AutofillStructureTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun showEveryKindOfField() {
        compose.runOnUiThread { compose.activity.excludeFromAutofill() }
        compose.setContent {
            Column {
                PasswordField(remember { TextFieldState() }, "Mật khẩu", "password")
                RecoveryKeyField(remember { TextFieldState() }, "Khoá khôi phục", "recovery")
                ContentTextField(remember { TextFieldState() }, "content")
            }
            SecureAlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                text = { PasswordField(remember { TextFieldState() }, "Mật khẩu", "dialog") },
            )
        }
        // TEST FIXTURES ONLY — not real secrets
        for (tag in FIELDS) compose.onNodeWithTag(tag).performTextInput("$TYPED-$tag")
        compose.waitForIdle()
    }

    /** Every value and text in what the service would be sent for a request with [flags]. */
    private fun sent(flags: Int): List<String> = compose.runOnUiThread {
        val constructor = AssistStructure::class.java.getDeclaredConstructor(
            Activity::class.java, Boolean::class.java, Int::class.java,
        )
        constructor.isAccessible = true
        val structure = constructor.newInstance(compose.activity, true, flags)
        (0 until structure.windowNodeCount).flatMap { texts(structure.getWindowNodeAt(it).rootViewNode) }
    }

    private fun texts(node: AssistStructure.ViewNode): List<String> {
        val value = node.autofillValue?.takeIf { it.isText }?.textValue
        val own = listOfNotNull(value, node.text, node.hint, node.contentDescription).map { it.toString() }
        return own + (0 until node.childCount).flatMap { texts(node.getChildAt(it)) }
    }

    private fun assertNothingTyped(flags: Int) = assertEquals(emptyList(), sent(flags).filter { TYPED in it })

    @Test
    fun focusingAFieldSendsNothing() {
        assertNothingTyped(flags = 0)
        assertNothingTyped(FLAG_PASSWORD_INPUT_TYPE)
    }

    /** "Autofill" in the menu of a text field: Android then leaves out no view, whatever the window asks for. */
    @Ignore("Fails: the typed text of every field is sent. Waits for the owner's choice of the fix (BACKLOG)")
    @Test
    fun askingForAutofillByHandSendsNothing() = assertNothingTyped(FillRequest.FLAG_MANUAL_REQUEST)

    /** A switch of the platform (remote configuration) that makes every request like the one above. */
    @Ignore("Fails: the typed text of every field is sent. Waits for the owner's choice of the fix (BACKLOG)")
    @Test
    fun aPlatformThatIncludesEveryViewGetsNothing() {
        val manager = compose.activity.getSystemService(AutofillManager::class.java)
        val include = AutofillManager::class.java.declaredFields.filter { "ShouldInclude" in it.name }
        assertTrue(include.isNotEmpty(), "Android has renamed the switch: look for the new one")
        for (field in include) {
            field.isAccessible = true
            field.setBoolean(manager, true)
        }
        assertNothingTyped(flags = 0)
    }

    private companion object {
        const val TYPED = "da-go"

        /** Hidden in FillRequest: what Android adds when a password field has the focus. */
        const val FLAG_PASSWORD_INPUT_TYPE = 4
        val FIELDS = listOf("password", "recovery", "content", "dialog")
    }
}
