package app.privatediary.desktop.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.LockReason
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** Startup paths through the controller (SPEC 5.5 OneDrive, 5.1 step 4 Windows account, one running copy). */
class StartupFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private var app: ComposeApp? = null

    @AfterTest
    fun cleanUp() {
        app?.desktop?.close()
    }

    @Test
    fun `a data directory inside OneDrive is announced before setup, on every start`() {
        val a = ComposeApp(rule, TestDesktop(oneDrive = true)).also { app = it }
        a.start()
        a.waitFor(UiTags.ONEDRIVE_WARNING)
        rule.onNodeWithTag(UiTags.CONTINUE).performClick()
        a.waitFor(UiTags.SETUP_SCREEN)
    }

    @Test
    fun `a second copy of the app is refused`() {
        val a = ComposeApp(rule).also { app = it }
        a.desktop.dataDirectory.acquireInstanceLock().use {
            a.start()
            a.waitFor(UiTags.STARTUP_MESSAGE)
        }
    }

    @Test
    fun `with the Windows option on, the lock screen opens with one click and no password`() {
        val a = ComposeApp(rule).also { app = it }
        val pw = randomPasswordText()
        a.start()
        a.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.REMEMBER_ON_WINDOWS).performClick()
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        a.waitFor(UiTags.MAIN_SCREEN)
        a.desktop.session.lock(LockReason.WINDOWS_SESSION_LOCKED)
        a.waitFor(UiTags.UNLOCK_WINDOWS_ACCOUNT)
        rule.onNodeWithTag(UiTags.UNLOCK_WINDOWS_ACCOUNT).assertIsDisplayed().performClick()
        a.waitFor(UiTags.MAIN_SCREEN)
        assertEquals(1, a.desktop.account.unprotectCalls)
    }
}
