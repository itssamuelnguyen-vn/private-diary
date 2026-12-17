package app.privatediary.security

import android.app.Activity
import android.app.assist.AssistStructure
import android.service.autofill.FillRequest
import android.view.View
import android.view.autofill.AutofillManager
import android.widget.EditText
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

    /** Every node of what the service would be sent for a request with [flags]. */
    private fun sent(flags: Int): List<AssistStructure.ViewNode> = compose.runOnUiThread {
        val constructor = AssistStructure::class.java.getDeclaredConstructor(
            Activity::class.java, Boolean::class.java, Int::class.java,
        )
        constructor.isAccessible = true
        val structure = constructor.newInstance(compose.activity, true, flags)
        (0 until structure.windowNodeCount).flatMap { nodes(structure.getWindowNodeAt(it).rootViewNode) }
    }

    private fun nodes(node: AssistStructure.ViewNode): List<AssistStructure.ViewNode> =
        listOf(node) + (0 until node.childCount).flatMap { nodes(node.getChildAt(it)) }

    private fun assertNothingTyped(sent: List<AssistStructure.ViewNode>) {
        val texts = sent.flatMap { node ->
            val value = node.autofillValue?.takeIf { it.isText }?.textValue
            listOfNotNull(value, node.text, node.hint, node.contentDescription).map { it.toString() }
        }
        assertEquals(emptyList(), texts.filter { TYPED in it })
    }

    /** Every field is in there, and empty: without the first the second would prove nothing. */
    private fun assertEveryFieldIsEmpty(sent: List<AssistStructure.ViewNode>) {
        val fields = sent.filter { it.className == EditText::class.java.name }
        assertEquals(FIELDS.size, fields.size, "the fields are not in the structure: this test shows nothing")
        assertEquals(List(FIELDS.size) { "" }, fields.map { it.autofillValue?.textValue?.toString().orEmpty() })
        assertTrue(fields.all { it.autofillType == View.AUTOFILL_TYPE_NONE }, "a field offers itself to autofill")
        assertNothingTyped(sent)
    }

    @Test
    fun focusingAFieldSendsNothing() {
        assertNothingTyped(sent(flags = 0))
        assertNothingTyped(sent(FLAG_PASSWORD_INPUT_TYPE))
    }

    /** "Autofill" in the menu of a text field. */
    @Test
    fun askingForAutofillByHandSendsNothing() = assertEveryFieldIsEmpty(sent(FillRequest.FLAG_MANUAL_REQUEST))

    /** The same when the platform is set up to include every view. */
    @Test
    fun aPlatformThatIncludesEveryViewGetsNothing() {
        val manager = compose.activity.getSystemService(AutofillManager::class.java)
        val include = AutofillManager::class.java.declaredFields.filter { "ShouldInclude" in it.name }
        assertTrue(include.isNotEmpty(), "Android has renamed the switch: look for the new one")
        for (field in include) {
            field.isAccessible = true
            field.setBoolean(manager, true)
        }
        assertEveryFieldIsEmpty(sent(flags = 0))
    }

    private companion object {
        const val TYPED = "da-go"

        /** Hidden in FillRequest: what Android adds when a password field has the focus. */
        const val FLAG_PASSWORD_INPUT_TYPE = 4
        val FIELDS = listOf("password", "recovery", "content", "dialog")
    }
}
