// KeyEvent(key, type): the test injector cannot send the key repeats AWT delivers for a held key.
@file:OptIn(InternalComposeUiApi::class)

package app.privatediary.desktop.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.ui.theme.AppColors
import app.privatediary.shared.transfer.PackageLimits
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.desktop.security.LockReason
import kotlin.io.path.exists
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * SPEC 5.4 on the screens: export the Ready drafts with a strong transfer password (a weak one cannot even be
 * submitted), then "mark as sent" destroys them and, by default, the package file still in place.
 */
@OptIn(ExperimentalTestApi::class)
class ExportFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)
    private val pw = randomPasswordText()
    private val transfer = randomPasswordText()

    @AfterTest
    fun cleanUp() = app.desktop.close()

    private fun readyDraft(title: String) {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.TITLE).performTextInput(title)
        rule.onNodeWithTag(UiTags.BODY).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Enter) } }
        app.waitUntil { rule.onAllNodes(hasText(S.EXPORT_BUTTON.format(1))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `the export dialog lists the Ready drafts with their word count and closes on Esc`() {
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNode(hasText("Gửi đi") and hasAnyAncestor(hasTestTag(UiTags.EXPORT_LIST))).assertExists()
        rule.onNode(hasText(S.WORD_COUNT.format(2)) and hasAnyAncestor(hasTestTag(UiTags.EXPORT_LIST))).assertExists()
        rule.onNodeWithTag(UiTags.EXPORT_NOTE).assertExists()
        rule.onNodeWithTag(UiTags.EXPORT_DIALOG).performKeyInput { pressKey(Key.Escape) }
        app.waitUntil { rule.onAllNodes(hasTestTag(UiTags.EXPORT_DIALOG)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `the exported dialog has the focus on Close, so Esc closes it`() {
        // 7d-D K15: after the "save as" dialog the focus was nowhere and Esc did nothing.
        exportTo(app.desktop.base.resolve("PrivateDiary-esc.pdpkg"))
        rule.waitForIdle()
        rule.onNodeWithTag(UiTags.EXPORT_DIALOG).assertIsFocused()
        rule.onNodeWithTag(UiTags.EXPORT_DIALOG).performKeyInput { pressKey(Key.Escape) }
        app.waitUntil { rule.onAllNodes(hasTestTag(UiTags.EXPORT_DIALOG)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a weak transfer password cannot be submitted`() {
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        // TEST FIXTURE ONLY — not a real secret
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput("1234567890")
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput("1234567890")
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).assertIsNotEnabled()
    }

    /** One raw key event to the focused element of [tag]'s window or dialog (a held key repeats its key-down). */
    private fun send(key: Key, type: KeyEventType, tag: String) {
        rule.onNodeWithTag(tag).performKeyPress(KeyEvent(key = key, type = type))
        rule.waitForIdle()
    }

    private fun exportTo(target: java.nio.file.Path) {
        app.packageTarget = target
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).performClick()
        app.waitFor(UiTags.EXPORT_DONE)
    }

    @Test
    fun `Enter or keypad Enter held through the export dialogs destroys nothing`() {
        val target = app.desktop.base.resolve("PrivateDiary-held.pdpkg")
        exportTo(target)
        // Held on "exported": its repeats do nothing; only the release (a full press) opens the question.
        rule.onNodeWithTag(UiTags.EXPORT_DIALOG).requestFocus()
        repeat(HELD_REPEATS) { send(Key.Enter, KeyEventType.KeyDown, UiTags.EXPORT_DIALOG) }
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.MARK_SENT_DIALOG)).fetchSemanticsNodes().isEmpty())
        send(Key.Enter, KeyEventType.KeyUp, UiTags.EXPORT_DIALOG)
        app.waitFor(UiTags.MARK_SENT_DIALOG)
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).assertIsOn()
        rule.onNodeWithTag(UiTags.CANCEL).assertIsFocused()
        // Irreversible (the package goes too): no Enter, held or pressed, keypad or not, confirms it, even with the
        // focus moved off "Huỷ" onto the dialog itself.
        rule.onNodeWithTag(UiTags.MARK_SENT_DIALOG).requestFocus()
        for (key in listOf(Key.NumPadEnter, Key.Enter)) {
            repeat(HELD_REPEATS) { send(key, KeyEventType.KeyDown, UiTags.MARK_SENT_DIALOG) }
            send(key, KeyEventType.KeyUp, UiTags.MARK_SENT_DIALOG)
        }
        rule.onNodeWithTag(UiTags.MARK_SENT_DIALOG).assertExists()
        assertEquals(1, app.desktop.session.withOutbox { it.list() }.size, "no draft was destroyed")
        // On "Huỷ" (where the dialog starts), Enter cancels.
        rule.onNodeWithTag(UiTags.CANCEL).requestFocus().performKeyInput { pressKey(Key.Enter) }
        app.waitUntil { rule.onAllNodes(hasTestTag(UiTags.MARK_SENT_DIALOG)).fetchSemanticsNodes().isEmpty() }
        assertEquals(1, app.desktop.session.withOutbox { it.list() }.size, "no draft was destroyed")
        assertTrue(target.exists(), "the package was not deleted")
    }

    @Test
    fun `Enter held in the editor never confirms the export dialog opened meanwhile`() {
        val target = app.desktop.base.resolve("PrivateDiary-editor.pdpkg")
        app.packageTarget = target
        readyDraft("Gửi đi")
        send(Key.Enter, KeyEventType.KeyDown, UiTags.BODY)
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(transfer)
        repeat(HELD_REPEATS) { send(Key.Enter, KeyEventType.KeyDown, UiTags.EXPORT_DIALOG) }
        send(Key.Enter, KeyEventType.KeyUp, UiTags.EXPORT_DIALOG)
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasTestTag(UiTags.EXPORT_DONE)).fetchSemanticsNodes().isEmpty())
        assertFalse(target.exists(), "the held key exported nothing")
    }

    @Test
    fun `too many different tags in one package are said, and nothing is written`() {
        val target = app.desktop.base.resolve("PrivateDiary-tags.pdpkg")
        app.packageTarget = target
        readyDraft("Gửi đi")
        app.desktop.session.withOutbox { outbox ->
            repeat(PackageLimits.TAGS / PackageLimits.TAGS_PER_ITEM + 1) { i ->
                val tags = List(PackageLimits.TAGS_PER_ITEM) { "t$i-$it" }
                outbox.markReady(outbox.newDraft(content(title = "bài $i", tags = tags)).itemId)
            }
        }
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).performClick()
        val said = S.EXPORT_TOO_MANY_TAGS.format(PackageLimits.TAGS)
        assertTrue("10.000" in said || "10,000" in said, said)
        app.waitUntil { rule.onAllNodes(hasText(said)).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(target.exists())
    }

    @Test
    fun `a package target picked after the app locked is dropped`() {
        // Review phase-5c-ui #5: the "save as" dialog is still open when the app locks; the user picks a file then.
        val target = app.desktop.base.resolve("PrivateDiary-after-lock.pdpkg")
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(transfer)
        val dialog = CompletableDeferred<java.nio.file.Path?>()
        app.packageTargetPending = dialog
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).performClick()
        rule.waitForIdle()
        app.desktop.session.lock(LockReason.WINDOWS_SESSION_LOCKED)
        app.waitFor(UiTags.LOCK_SCREEN)
        dialog.complete(target)
        rule.waitForIdle()
        app.desktop.session.awaitCleanup()
        assertFalse(target.exists(), "nothing exported after the lock")
        val part = target.resolveSibling(target.fileName.toString() + ".part")
        assertFalse(part.exists(), "not even a partial package")
    }

    @Test
    fun `export, then mark as sent destroys the drafts and the package file`() {
        val target = app.desktop.base.resolve("PrivateDiary-test.pdpkg")
        app.packageTarget = target
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(transfer)
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).performClick()
        app.waitFor(UiTags.EXPORT_DONE)
        val titles = password(transfer).use { p ->
            target.toFile().inputStream().buffered().use { input ->
                val verified = PackageReader(sodium).verify(input, PackageSecret.TransferPassword(p))
                verified.use { v -> v.preview.map { it.title } }
            }
        }
        assertEquals(listOf("Gửi đi"), titles)

        rule.onNodeWithTag(UiTags.MARK_SENT_NOW).performClick()
        app.waitFor(UiTags.MARK_SENT_DIALOG)
        rule.onNode(hasText("• Gửi đi") and hasAnyAncestor(hasTestTag(UiTags.MARK_SENT_DIALOG))).assertExists()
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).assertIsOn()
        // Deleting the package too cannot be undone: `danger` then, the accent when the package is kept.
        val confirm = rule.onNodeWithTag(UiTags.MARK_SENT_CONFIRM)
        assertEquals(AppColors.Light.danger, confirm.fillColor())
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).performClick()
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).assertIsOff()
        assertEquals(AppColors.Light.accent, confirm.fillColor())
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).performClick()
        rule.onNodeWithTag(UiTags.DELETE_PACKAGE).assertIsOn()
        assertEquals(AppColors.Light.danger, confirm.fillColor())
        confirm.performClick()
        app.waitUntil { app.desktop.session.withOutbox { it.list() }.isEmpty() }
        app.waitUntil { !target.exists() }
        assertFalse(target.exists())
    }

    private companion object {
        const val HELD_REPEATS = 5
    }
}
