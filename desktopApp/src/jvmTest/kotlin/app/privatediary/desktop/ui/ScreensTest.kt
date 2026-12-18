package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.ui.lock.KeyMissingScreen
import app.privatediary.desktop.ui.lock.LockMessage
import app.privatediary.desktop.ui.lock.LockScreen
import app.privatediary.desktop.ui.lock.LockUiState
import app.privatediary.desktop.ui.lock.OneDriveWarningScreen
import app.privatediary.desktop.ui.lock.breakablePath
import app.privatediary.desktop.ui.lock.OutboxProblemScreen
import app.privatediary.desktop.ui.lock.OutboxProblemUiState
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** The lock and startup screens with given states (SPEC 4.2 adapted, 5.1 step 4, 5.5, 6.5). */
@OptIn(ExperimentalTestApi::class) // performKeyInput
class ScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private fun lock(state: LockUiState, remaining: Long = 0, onUnlock: (CharSequence) -> Unit = {}) = rule.setContent {
        LockScreen(state, { remaining }, onUnlock, {}, {})
    }

    @Test
    fun `the lock screen hands the password over once and wipes the field`() {
        val received = mutableListOf<String>()
        lock(LockUiState()) { received += it.toString() }
        // TEST FIXTURE ONLY — not a real secret
        rule.onNodeWithTag(UiTags.PASSWORD).performTextInput("mật khẩu thử")
        rule.onNodeWithTag(UiTags.UNLOCK).performClick()
        assertEquals(listOf("mật khẩu thử"), received)
        assertEquals("", rule.onNodeWithTag(UiTags.PASSWORD).editableText())
    }

    @Test
    fun `a lockout shows the countdown and blocks unlocking`() {
        lock(LockUiState(message = LockMessage.LockedOut(untilMs = 0)), remaining = 90_000)
        rule.onNodeWithTag(UiTags.LOCKOUT).assert(hasText(S.LOCKED_OUT.format(1L, 30L)))
        rule.onNodeWithTag(UiTags.UNLOCK).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.PASSWORD).assertIsNotEnabled()
    }

    @Test
    fun `the Windows account button shows only when the option is on`() {
        lock(LockUiState(windowsAccountEnabled = false))
        rule.onAllNodes(hasTestTag(UiTags.UNLOCK_WINDOWS_ACCOUNT)).assertCountEquals(0)
    }

    @Test
    fun `a Windows refusal shows its code and offers to turn the option off`() {
        lock(LockUiState(windowsAccountEnabled = true, message = LockMessage.WindowsAccountFailed(5)))
        rule.onNodeWithTag(UiTags.ERROR).assert(hasText(S.WINDOWS_ACCOUNT_FAILED.format(5)))
        rule.onNodeWithTag(UiTags.DISABLE_WINDOWS_ACCOUNT).assertIsDisplayed()
        rule.onNodeWithTag(UiTags.UNLOCK_WINDOWS_ACCOUNT).assertIsEnabled()
    }

    @Test
    fun `the OneDrive warning names the folder and waits for a choice`() {
        var continued = 0
        var quit = 0
        val folder = """C:\Users\An\OneDrive"""
        rule.setContent { OneDriveWarningScreen(folder, { continued++ }, { quit++ }) }
        rule.onNodeWithTag(UiTags.ONEDRIVE_TEXT).assert(hasText(breakablePath(folder), substring = true))
        rule.onNodeWithTag(UiTags.QUIT).performClick()
        rule.onNodeWithTag(UiTags.CONTINUE).performClick()
        assertEquals(1 to 1, continued to quit)
    }

    @Test
    fun `deleting an orphaned outbox needs XOA typed, also with combining marks`() {
        val deleted = mutableListOf<String>()
        rule.setContent { KeyMissingScreen(failed = false, onDelete = { deleted += it }, onQuit = {}) }
        rule.onNodeWithTag(UiTags.DELETE_AND_START_OVER).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.DELETE_CONFIRMATION).performTextInput("xo")
        rule.onNodeWithTag(UiTags.DELETE_AND_START_OVER).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.DELETE_CONFIRMATION).performTextInput(Normalizer.normalize("á", Normalizer.Form.NFD))
        rule.onNodeWithTag(UiTags.DELETE_AND_START_OVER).assertIsEnabled().performClick()
        assertEquals(1, deleted.size)
    }

    @Test
    fun `Enter in the XOA confirmation field never deletes the outbox`() {
        val deleted = mutableListOf<String>()
        rule.setContent { KeyMissingScreen(failed = false, onDelete = { deleted += it }, onQuit = {}) }
        rule.onNodeWithTag(UiTags.DELETE_CONFIRMATION).performTextInput("XOÁ")
        rule.onNodeWithTag(UiTags.DELETE_AND_START_OVER).assertIsEnabled()
        rule.onNodeWithTag(UiTags.DELETE_CONFIRMATION).performKeyInput {
            pressKey(Key.Enter)
            pressKey(Key.NumPadEnter)
        }
        assertEquals(emptyList(), deleted, "only a click on the delete button deletes (review phase-5c-ui #3)")
    }

    @Test
    fun `an outbox from a newer app can only be locked again`() {
        rule.setContent {
            OutboxProblemScreen(OutboxProblemUiState(UnlockResult.OutboxFromNewerVersion, "PC"), {}, {}, {})
        }
        rule.onNodeWithTag(UiTags.OUTBOX_PROBLEM_TEXT).assert(hasText(S.OUTBOX_NEWER_BODY.text))
        rule.onAllNodes(hasTestTag(UiTags.CREATE_EMPTY_OUTBOX)).assertCountEquals(0)
        rule.onNodeWithTag(UiTags.LOCK_AGAIN).assertIsDisplayed()
    }
}
