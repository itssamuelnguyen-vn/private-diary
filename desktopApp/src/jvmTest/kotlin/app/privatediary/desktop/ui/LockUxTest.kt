package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.randomPasswordText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.cancel
import org.junit.Rule

/**
 * Lock screen and password fields (SPEC 4.2, 6.6; owner's checks 2026-12-05): the lockout shows right after the 5th
 * wrong password, and no password field ever undoes or redoes, whoever deleted the text.
 */
@OptIn(ExperimentalTestApi::class)
class LockUxTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)
    private val pw = randomPasswordText()

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.close()
    }

    private fun setUpAndLock() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.BODY).ctrl(Key.L)
        app.waitFor(UiTags.LOCK_SCREEN)
    }

    private fun shown(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNodeInteraction.ctrl(key: Key, shift: Boolean = false) = performKeyInput {
        withKeyDown(Key.CtrlLeft) { if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key) }
    }

    /** Deletes everything in the field the way a user does: select all, then Backspace. */
    private fun SemanticsNodeInteraction.deleteAll() {
        ctrl(Key.A)
        performKeyInput { pressKey(Key.Backspace) }
    }

    private fun assertUndoRedoDoNothing(tag: String) {
        val field = rule.onNodeWithTag(tag)
        field.performTextInput("bị-xoá-bởi-người-dùng")
        field.deleteAll()
        assertEquals("", field.editableText())
        field.ctrl(Key.Z)
        assertEquals("", field.editableText(), "Ctrl+Z brought back deleted text in $tag")
        field.ctrl(Key.Y)
        field.ctrl(Key.Z, shift = true)
        assertEquals("", field.editableText(), "redo brought back deleted text in $tag")
        field.performTextInput("giữ-nguyên")
        field.ctrl(Key.Z)
        assertEquals("giữ-nguyên", field.editableText(), "Ctrl+Z undid typing in $tag")
    }

    @Test
    fun `the fifth wrong password shows the countdown at once and disables the field and the button`() {
        setUpAndLock()
        repeat(5) { n ->
            rule.onNodeWithTag(UiTags.PASSWORD).performTextInput(randomPasswordText())
            rule.onNodeWithTag(UiTags.UNLOCK).performClick()
            app.waitUntil { app.desktop.vaultFailures() == n + 1 && (shown(UiTags.ERROR) || shown(UiTags.LOCKOUT)) }
            rule.waitForIdle()
            if (n < 4) rule.onNodeWithTag(UiTags.PASSWORD).assertIsEnabled()
        }
        app.waitFor(UiTags.LOCKOUT, timeoutMs = 3_000)
        rule.onNodeWithTag(UiTags.PASSWORD).assertIsNotEnabled()
        rule.onNodeWithTag(UiTags.UNLOCK).assertIsNotEnabled()
    }

    @Test
    fun `undo and redo never bring back what the user deleted from a new password field`() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        assertUndoRedoDoNothing(UiTags.NEW_PASSWORD)
        assertUndoRedoDoNothing(UiTags.CONFIRM_PASSWORD)
    }

    @Test
    fun `undo and redo never bring back what the user deleted from the lock screen field`() {
        setUpAndLock()
        assertUndoRedoDoNothing(UiTags.PASSWORD)
    }
}
