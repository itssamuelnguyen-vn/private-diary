package app.privatediary.security

import android.app.Activity
import android.view.WindowManager
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import app.privatediary.BuildConfig
import app.privatediary.ui.TestBuild
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * SPEC 9.1 (T2): the screen-capture switch of the UI audit does not exist in release builds. Even with the debug marker
 * file planted in `no_backup/`, the window and every dialog keep FLAG_SECURE.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseAlwaysSecureTest {
    private fun newActivity(): Activity = Robolectric.buildActivity(Activity::class.java).create().get()

    @Test
    fun `release build is not a debug build and has no marker file name`() {
        assertFalse(BuildConfig.DEBUG)
        assertEquals("", DebugCapture.markerName)
    }

    @Test
    fun `release window keeps FLAG_SECURE even when the debug marker file exists`() {
        val activity = newActivity()
        File(activity.noBackupFilesDir, "debug-allow-screencapture").apply {
            parentFile?.mkdirs()
            writeText("")
        }

        val captureAllowed = activity.secureWindow()

        assertFalse(captureAllowed)
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun `release build has no test build banner and no text for it`() {
        // Owner, 2026-12-18: the banner and its string exist only in the debug and benchmark builds (src/testBuilds).
        assertFalse(TestBuild.isTestBuild)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(0, context.resources.getIdentifier("test_build_banner", "string", context.packageName))
    }

    @Test
    fun `release dialogs stay secure even when asked to allow capture`() {
        assertEquals(SecureFlagPolicy.SecureOn, dialogSecurePolicy(captureAllowed = true))
        assertEquals(SecureFlagPolicy.SecureOn, dialogSecurePolicy(captureAllowed = false))
    }
}
