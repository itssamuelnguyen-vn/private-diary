package app.privatediary.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Owner, 2026-12-18: the debug build always shows the "test build" banner above every screen. */
@RunWith(AndroidJUnit4::class)
class TestBuildBannerTest {
    @get:Rule
    val compose = createComposeRule()

    private val text get() = ApplicationProvider.getApplicationContext<android.content.Context>()
        .getString(R.string.test_build_banner)

    @Test
    fun `the debug build is a test build`() {
        assertTrue(TestBuild.isTestBuild)
    }

    @Test
    fun `the banner is above the screen even when screen capture is not allowed`() {
        compose.setContent { AppFrame(captureAllowed = false) { Text("screen") } }
        compose.onNodeWithTag(UiTags.TEST_BUILD_BANNER).assertIsDisplayed()
        compose.onNodeWithText(text).assertIsDisplayed()
        compose.onNodeWithText("screen").assertIsDisplayed()
        val banner = compose.onNodeWithTag(UiTags.TEST_BUILD_BANNER).getBoundsInRoot()
        val screen = compose.onNodeWithText("screen").getBoundsInRoot()
        assertTrue(banner.bottom <= screen.top, "the banner must not cover the screen")
    }

    @Test
    fun `both banners show when screen capture is allowed, the test build one on top`() {
        compose.setContent { AppFrame(captureAllowed = true) { Text("screen") } }
        val test = compose.onNodeWithTag(UiTags.TEST_BUILD_BANNER).getBoundsInRoot()
        val capture = compose.onNodeWithTag(UiTags.DEBUG_CAPTURE_BANNER).getBoundsInRoot()
        assertTrue(test.bottom <= capture.top, "test build banner above the screen-capture banner")
    }
}
