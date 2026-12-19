package app.privatediary.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Review 7e-A P1 (SPEC 6.6) on the phone: what is typed in the lock screen's password field stays through a
 * configuration change (the activity is recreated) and is gone once the app has really left the screen.
 */
@RunWith(AndroidJUnit4::class)
class SecretFieldsInstrumentedTest {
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

    /** The length of what the field holds (the node shows masks only). */
    private fun typedLength(): Int = compose.onNodeWithTag(UiTags.LOCK_PASSWORD).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.EditableText)?.text?.length ?: 0

    @Test
    fun theLockScreenPasswordSurvivesARecreateButNotLeavingTheApp() {
        TestApp.installKeyfile()
        val launched = ActivityScenario.launch(MainActivity::class.java).also { scenario = it }
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextInput(TYPED)
        compose.waitForIdle()
        assertEquals(TYPED.length, typedLength())

        launched.recreate()
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        assertEquals(TYPED.length, typedLength(), "a configuration change keeps the text")

        launched.moveToState(Lifecycle.State.CREATED)
        launched.moveToState(Lifecycle.State.RESUMED)
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        assertEquals(0, typedLength(), "leaving the app wipes the text")
    }

    private companion object {
        /** Test data. */
        const val TYPED = "Kt7Qp9Mv3"
    }
}
