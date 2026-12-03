package app.privatediary.ui

import android.view.WindowManager
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.security.FailedAttempts
import app.privatediary.textOfTag
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Review finding 7: the recovery key screen keeps the display on while the key is visible; going to the background
 * hides the key, and only the password just created shows the same key again (a wrong one counts, SPEC 4.2).
 */
@RunWith(AndroidJUnit4::class)
class OnboardingKeyInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        TestApp.reset()
        TestApp.get<OnboardingInteractor>().discard()
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.get<OnboardingInteractor>().discard()
        TestApp.reset()
    }

    private fun keepScreenOn(): Boolean {
        var on = false
        checkNotNull(scenario).onActivity {
            on = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        }
        return on
    }

    private fun groups() = (0 until 14).map { compose.textOfTag(UiTags.RECOVERY_GROUP_PREFIX + it) }

    @Test
    fun backgroundHidesTheKeyAndTheNewPasswordShowsTheSameKeyAgain() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        compose.onNodeWithTag(UiTags.INTRO_CONTINUE).performClick()
        val password = TestApp.randomPassword()
        compose.onNodeWithTag(UiTags.PASSWORD).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.PASSWORD_CONFIRM).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.PASSWORD_SUBMIT).performClick()
        compose.waitForTag(UiTags.RECOVERY_CONTINUE, timeoutMs = 30_000)
        val shown = groups()
        assertTrue(keepScreenOn(), "FLAG_KEEP_SCREEN_ON while the key is shown")

        // Background (the same Activity callbacks as a screen off): onStop.
        checkNotNull(scenario).moveToState(Lifecycle.State.CREATED)
        checkNotNull(scenario).moveToState(Lifecycle.State.RESUMED)
        compose.waitForTag(UiTags.RECOVERY_HIDDEN)
        assertEquals(0, compose.onAllNodesWithTag(UiTags.RECOVERY_GROUP_PREFIX + 0).fetchSemanticsNodes().size)
        assertFalse(keepScreenOn(), "no FLAG_KEEP_SCREEN_ON while the key is hidden")

        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL_PASSWORD).performTextReplacement(TestApp.randomPassword())
        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL).performClick()
        compose.waitForTag(UiTags.LOCK_ERROR, timeoutMs = 30_000)
        assertEquals(1, runBlocking { TestApp.get<FailedAttempts>().failures() })
        assertEquals(0, compose.onAllNodesWithTag(UiTags.RECOVERY_GROUP_PREFIX + 0).fetchSemanticsNodes().size)

        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL_PASSWORD).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL).performClick()
        compose.waitForTag(UiTags.RECOVERY_CONTINUE, timeoutMs = 30_000)
        assertEquals(shown, groups(), "the same key comes back, no new key is created")
        assertEquals(0, runBlocking { TestApp.get<FailedAttempts>().failures() })
        assertTrue(keepScreenOn())
    }
}
