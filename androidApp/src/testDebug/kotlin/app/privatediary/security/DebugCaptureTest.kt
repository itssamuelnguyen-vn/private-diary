package app.privatediary.security

import android.app.Activity
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.UiTags
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** SPEC 9.1: the debug-only screen-capture switch of the UI audit. Off unless the marker file exists. */
@RunWith(AndroidJUnit4::class)
class DebugCaptureTest {
    @get:Rule
    val compose = createComposeRule()

    private fun newActivity(): Activity = Robolectric.buildActivity(Activity::class.java).create().get()

    private fun Activity.isSecure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun `debug window keeps FLAG_SECURE when there is no marker file`() {
        val activity = newActivity()
        File(activity.noBackupFilesDir, "debug-allow-screencapture").delete()

        assertFalse(activity.secureWindow())
        assertTrue(activity.isSecure())
        assertEquals(SecureFlagPolicy.SecureOn, dialogSecurePolicy(captureAllowed = false))
    }

    @Test
    fun `debug window leaves FLAG_SECURE off when the marker file exists`() {
        val activity = newActivity()
        File(activity.noBackupFilesDir, "debug-allow-screencapture").apply {
            parentFile?.mkdirs()
            writeText("")
        }

        assertTrue(activity.secureWindow())
        assertFalse(activity.isSecure())
        assertEquals(SecureFlagPolicy.SecureOff, dialogSecurePolicy(captureAllowed = true))
    }

    @Test
    fun `debug banner is shown`() {
        compose.setContent { DebugCapture.Banner() }
        compose.onNodeWithTag(UiTags.DEBUG_CAPTURE_BANNER).assertIsDisplayed()
    }
}
