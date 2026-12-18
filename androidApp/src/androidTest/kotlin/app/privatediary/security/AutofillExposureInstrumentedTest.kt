package app.privatediary.security

import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.autofill.AutofillManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ContentTextField
import app.privatediary.waitForTag
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 9.1 (T3) on the phone: an autofill service of another app ([AutofillProbeService]) is chosen in the settings of
 * Android and must get no value and no text of this app, when a field is focused and when autofill is asked for by
 * hand. The service the owner had chosen is put back afterwards (docs/PENDING-DEVICE.md: check it after the run).
 */
@RunWith(AndroidJUnit4::class)
class AutofillExposureInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var chosenBefore: String
    private var scenario: ActivityScenario<*>? = null

    @Before
    fun chooseTheProbe() {
        TestApp.reset()
        chosenBefore = shell("settings get secure $SETTING").trim()
        // Left by a run that was cut short: the service of the owner is not known any more.
        check(chosenBefore != PROBE) { "Choose the autofill service of the phone again (docs/PENDING-DEVICE.md)" }
        shell("settings put secure $SETTING $PROBE")
    }

    @After
    fun putBack() {
        if (chosenBefore.isEmpty() || chosenBefore == "null") {
            shell("settings delete secure $SETTING")
        } else {
            shell("settings put secure $SETTING $chosenBefore")
        }
        scenario?.close()
        TestApp.reset()
    }

    private fun shell(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    /** What the probe noted since the last [forget]: kinds and counts only. */
    private fun noted(): List<String> =
        shell("logcat -d -v raw -s AutofillProbe:I").lines().filter { it.startsWith("fill") || it.startsWith("save") }

    private fun forget() {
        shell("logcat -c")
    }

    /** No value of any field. (The label of a field may be there as text.) */
    private fun assertReceivedNothing(lines: List<String>) =
        assertTrue(lines.all { "values=0 " in it }, "an autofill service received typed text: $lines")

    /** Types into [tag], then asks for autofill by hand, as the menu of a field does. */
    private fun assertNeverSent(tag: String) {
        forget()
        compose.onNodeWithTag(tag).performClick()
        compose.onNodeWithTag(tag).performTextInput(TYPED)
        compose.waitForIdle()
        Thread.sleep(SETTLE_MS)
        assertReceivedNothing(noted())

        forget()
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        val view = (node.root as ViewRootForTest).view
        TestApp.onMain {
            val manager = view.context.getSystemService(AutofillManager::class.java)
            manager.requestAutofill(view, node.id, Rect(0, 0, 1, 1))
        }
        assertTrue(TestApp.waitUntil(WAIT_MS) { noted().isNotEmpty() }, "the request never reached the probe")
        assertReceivedNothing(noted())
    }

    /** The probe works at all: it sees an ordinary field. Without this the other test proves nothing. */
    @Test
    fun theProbeSeesAnOrdinaryField() {
        val launched = ActivityScenario.launch(ComponentActivity::class.java)
        scenario = launched
        lateinit var field: EditText
        launched.onActivity {
            field = EditText(it).apply { setText(TYPED) }
            it.setContentView(field)
        }
        forget()
        launched.onActivity { it.getSystemService(AutofillManager::class.java).requestAutofill(field) }
        assertTrue(TestApp.waitUntil(WAIT_MS) { noted().any { "values=1" in it } }, "probe not reached: ${noted()}")
    }

    @Test
    fun theLockScreenPasswordIsNeverSent() {
        TestApp.installKeyfile()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        assertNeverSent(UiTags.LOCK_PASSWORD)
    }

    /** Diary text is no password: Android itself would send its value. */
    @Test
    fun diaryTextIsNeverSent() {
        showInWindow { ContentTextField(remember { TextFieldState() }, "field") }
        assertNeverSent("field")
    }

    @Test
    fun aFieldInADialogIsNeverSent() {
        showInWindow {
            SecureAlertDialog({}, {}, text = { ContentTextField(remember { TextFieldState() }, "field") })
        }
        assertNeverSent("field")
    }

    /** A window set up like MainActivity's. */
    private fun showInWindow(content: @Composable () -> Unit) {
        val launched = ActivityScenario.launch(ComponentActivity::class.java)
        scenario = launched
        launched.onActivity {
            it.excludeFromAutofill()
            it.setContent(content = content)
        }
        compose.waitForTag("field")
    }

    private companion object {
        const val SETTING = "autofill_service"
        /** The probe service in this test APK (app.privatediary.debug.test or .benchmark.test). */
        val PROBE: String
            get() = InstrumentationRegistry.getInstrumentation().context.packageName +
                "/app.privatediary.security.AutofillProbeService"

        /** TEST FIXTURE ONLY — not a real secret. */
        const val TYPED = "chu-thu-autofill"
        const val WAIT_MS = 10_000L
        const val SETTLE_MS = 1_500L
    }
}
