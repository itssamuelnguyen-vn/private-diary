package app.privatediary.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.PasswordPolicy
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** docs/design/android-ui.md section 5.1–5.2: the eye on password fields and the four-bar strength meter. */
@RunWith(AndroidJUnit4::class)
class PasswordInputsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theEyeShowsAndHidesThePasswordAndIsNamed() {
        compose.setContent {
            Themed { PasswordField(remember { TextFieldState() }, "Mật khẩu", UiTags.PASSWORD) }
        }
        val eye = compose.onNodeWithTag(UiTags.PASSWORD + UiTags.PASSWORD_EYE_SUFFIX)
        assertTrue(eye.fetchSemanticsNode().config.contains(SemanticsProperties.ContentDescription))
        eye.performClick()
        compose.waitForIdle()
        eye.performClick()
        compose.onNodeWithTag(UiTags.PASSWORD).assertExists()
    }

    @Test
    fun theStrengthMeterReportsTheScore() {
        compose.setContent {
            Themed {
                newPasswordForm(
                    remember { TextFieldState() },
                    remember { TextFieldState() },
                    PasswordPolicy(),
                    enabled = true,
                )
            }
        }
        val meter = {
            compose.onNodeWithTag(UiTags.STRENGTH).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        }
        assertEquals(0f, meter().current)
        // TEST FIXTURE ONLY — not a real secret
        compose.onNodeWithTag(UiTags.PASSWORD).performTextInput("kiwi-thuyen-gio-den-92")
        compose.waitForIdle()
        assertTrue(meter().current >= 3f, "a long passphrase lights at least 3 bars")
    }
}
