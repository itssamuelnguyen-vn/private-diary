package app.privatediary.desktop.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import kotlin.test.AfterTest
import kotlin.test.Test
import org.junit.Rule

/** SPEC 9.2: a development run with capture allowed says so on every screen of the window. */
class DevCaptureWarningTest {
    @get:Rule
    val rule = createComposeRule()

    private var app: ComposeApp? = null

    @AfterTest
    fun cleanUp() {
        app?.desktop?.close()
    }

    @Test
    fun `with capture allowed the window shows the development warning above the screen`() {
        val a = ComposeApp(rule, devCaptureWarning = true).also { app = it }
        a.start()
        a.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.DEV_CAPTURE_WARNING)
            .assertIsDisplayed()
            .assertTextEquals(S.DEV_CAPTURE_WARNING.text)
    }

    @Test
    fun `without it there is no warning`() {
        val a = ComposeApp(rule).also { app = it }
        a.start()
        a.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.DEV_CAPTURE_WARNING).assertDoesNotExist()
    }
}
