package app.privatediary.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.privatediary.desktop.security.windows.assumeWindowsDesktop
import app.privatediary.desktop.security.windows.eventually
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * SPEC 5: no unexpected error ever shows Java's error dialog and closes the app. Compose's default window handler
 * did exactly that (the "Thêm ảnh" crash, 2026-12-05); [UnexpectedErrors] reports in the window instead.
 */
@OptIn(ExperimentalComposeUiApi::class)
class UnexpectedErrorsTest {
    @get:Rule
    val rule = createComposeRule()

    private var app: ComposeApp? = null

    @AfterTest
    fun cleanUp() {
        app?.desktop?.close()
    }

    @Test
    fun `an error on any other thread is reported and the previous handler comes back on close`() {
        val errors = UnexpectedErrors()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        errors.installAsDefault().use {
            val thread = Thread { throw IllegalStateException("boom") }
            thread.start()
            thread.join()
            assertEquals("IllegalStateException", errors.last.value)
        }
        assertSame(previous, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun `a Compose window that throws while composing stays open and reports it`() {
        assumeWindowsDesktop()
        val errors = UnexpectedErrors()
        var window: ComposeWindow? = null
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                setSize(200, 120)
                exceptionHandler = errors.windowExceptionHandlerFactory().exceptionHandler(this)
                setContent { throw IllegalStateException("drawn badly") }
                isVisible = true
            }
        }
        try {
            assertTrue(eventually { errors.last.value == "IllegalStateException" }, "reported: ${errors.last.value}")
            Thread.sleep(500) // Compose's default handler would close the window here
            SwingUtilities.invokeAndWait { assertTrue(checkNotNull(window).isDisplayable, "the window stays open") }
        } finally {
            SwingUtilities.invokeAndWait { window?.dispose() }
        }
    }

    @Test
    fun `the app shows the reported error above the screen until it is dismissed`() {
        val errors = UnexpectedErrors()
        val a = ComposeApp(rule, errors = errors).also { app = it }
        a.start()
        a.waitFor(UiTags.SETUP_SCREEN)
        errors.report(IllegalStateException("boom"))
        a.waitFor(UiTags.UNEXPECTED_ERROR)
        rule.onNodeWithTag(UiTags.UNEXPECTED_ERROR).assertIsDisplayed()
        rule.onNodeWithTag(UiTags.UNEXPECTED_ERROR_DISMISS).performClick()
        rule.onNodeWithTag(UiTags.UNEXPECTED_ERROR).assertDoesNotExist()
        assertNull(errors.last.value)
        rule.onNodeWithTag(UiTags.SETUP_SCREEN).assertIsDisplayed()
    }
}
