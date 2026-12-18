package app.privatediary.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.waitForTag
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Owner, 2026-12-18: the test builds (debug, benchmark) show the "test build" banner on setup and on the lock screen.
 */
@RunWith(AndroidJUnit4::class)
class TestBuildBannerInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
    }

    @Test
    fun setupShowsTheTestBuildBanner() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.ONBOARDING_STEP)
        compose.onNodeWithTag(UiTags.TEST_BUILD_BANNER).assertIsDisplayed()
    }

    @Test
    fun lockScreenShowsTheTestBuildBanner() {
        TestApp.installKeyfile()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.LOCK_SCREEN)
        compose.onNodeWithTag(UiTags.TEST_BUILD_BANNER).assertIsDisplayed()
    }
}
