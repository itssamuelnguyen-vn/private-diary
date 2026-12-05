package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.SessionState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import org.junit.Rule

/**
 * The desktop app end to end on its screens (SPEC 5.1, 5.2, 5.5): setup with the no-recovery-key warning and the
 * Windows option off, writing with autosave and shortcuts, Ctrl+L clears the screen, unlocking brings the draft back.
 */
@OptIn(ExperimentalTestApi::class)
class AppFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)
    private val pw = randomPasswordText()

    @AfterTest
    fun cleanUp() {
        // A pending autosave must not outlive the test: it would write into the deleted folder during the next one.
        app.scope.cancel()
        app.desktop.close()
    }

    private fun setUp() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
    }

    private fun ctrl(key: Key) =
        rule.onNodeWithTag(UiTags.BODY).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

    @Test
    fun `setup warns about the missing recovery key and keeps the Windows option off`() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NO_RECOVERY_WARNING).assertIsDisplayed()
        rule.onNodeWithTag(UiTags.REMEMBER_ON_WINDOWS).assertIsOff()
        rule.onAllNodes(hasTestTag(UiTags.REMEMBER_WARNING)).assertCountEquals(0)
        rule.onNodeWithTag(UiTags.REMEMBER_ON_WINDOWS).performClick()
        rule.onNodeWithTag(UiTags.REMEMBER_WARNING).assertIsDisplayed()
        rule.onNodeWithTag(UiTags.DEVICE_NAME).assert(hasText("Laptop thử"))
    }

    @Test
    fun `create stays disabled until the password is long, strong and repeated`() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.CREATE).assertIsNotEnabled()
        // TEST FIXTURE ONLY — not a real secret: 11 characters but a common password
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput("password123")
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput("password123")
        rule.onNodeWithTag(UiTags.PASSWORD_HINT).assert(hasText(S.PASSWORD_TOO_WEAK.text))
        rule.onNodeWithTag(UiTags.CREATE).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput("X")
        rule.onNodeWithTag(UiTags.PASSWORDS_DIFFER).assertIsDisplayed()
    }

    @Test
    fun `a new draft is autosaved, marked Ready with Ctrl+Enter and listed`() {
        setUp()
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.TITLE).performTextInput("Đà Lạt")
        rule.onNodeWithTag(UiTags.BODY).performTextInput("Trời se lạnh")
        rule.onNodeWithTag(UiTags.WORD_COUNT).assert(hasText(S.WORD_COUNT.format(5)))
        app.waitUntil { rule.onAllNodes(hasText(S.SAVED.text)).fetchSemanticsNodes().isNotEmpty() }
        ctrl(Key.Enter)
        app.waitUntil {
            app.desktop.session.withOutbox { s -> s.list().singleOrNull()?.state == DraftState.READY }
        }
        assertEquals("Đà Lạt", app.desktop.session.withOutbox { it.list().single().title })
        app.waitFor(UiTags.READY_TOGGLE)
        rule.onNodeWithTag(UiTags.EXPORT).assertIsEnabled()
    }

    @Test
    fun `an image picker that fails shows a message in the editor and the app keeps running`() {
        setUp()
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        app.pickImagesError = Error("Can't get drawing surface lock")
        rule.onNodeWithTag(UiTags.ADD_IMAGES).performClick()
        app.waitFor(UiTags.IMAGE_PROBLEM)
        rule.onNodeWithTag(UiTags.IMAGE_PROBLEM).assert(hasText(S.IMAGE_PICKER_FAILED.text))
        assertEquals(0, app.quitCalls)
        rule.onNodeWithTag(UiTags.BODY).performTextInput("vẫn gõ được")
        rule.onNodeWithTag(UiTags.BODY).assert(hasText("vẫn gõ được"))
        app.waitUntil { rule.onAllNodes(hasText(S.SAVED.text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `F11 hides the outbox column and Esc brings it back`() {
        setUp()
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        ctrlFree(Key.F11)
        rule.waitForIdle()
        rule.onAllNodes(hasTestTag(UiTags.OUTBOX_LIST)).assertCountEquals(0)
        ctrlFree(Key.Escape)
        app.waitFor(UiTags.OUTBOX_LIST)
    }

    private fun ctrlFree(key: Key) = rule.onNodeWithTag(UiTags.BODY).performKeyInput { pressKey(key) }

    @Test
    fun `Ctrl+L locks at once, clears the screen and the draft survives the lock`() {
        setUp()
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.TITLE).performTextInput("Không được mất")
        ctrl(Key.L)
        app.waitFor(UiTags.LOCK_SCREEN)
        assertEquals(SessionState.LOCKED, app.desktop.session.state.value)
        rule.onAllNodes(hasText("Không được mất", substring = true)).assertCountEquals(0)
        assertTrue(app.desktop.clipboard.clears >= 1)

        rule.onNodeWithTag(UiTags.PASSWORD).performTextInput(randomPasswordText())
        rule.onNodeWithTag(UiTags.UNLOCK).performClick()
        app.waitFor(UiTags.ERROR)
        rule.onNodeWithText(S.WRONG_PASSWORD.text).assertIsDisplayed()
        assertEquals("", rule.onNodeWithTag(UiTags.PASSWORD).editableText())

        rule.onNodeWithTag(UiTags.PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.UNLOCK).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        app.waitUntil { rule.onAllNodes(hasText("Không được mất")).fetchSemanticsNodes().isNotEmpty() }
    }
}
