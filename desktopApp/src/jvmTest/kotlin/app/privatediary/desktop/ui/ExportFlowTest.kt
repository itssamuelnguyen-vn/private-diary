package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `a weak transfer password cannot be submitted`() {
        readyDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.EXPORT).performClick()
        app.waitFor(UiTags.EXPORT_DIALOG)
        // TEST FIXTURE ONLY — not a real secret
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput("1234567890")
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput("1234567890")
        rule.onNodeWithTag(UiTags.EXPORT_CONFIRM).assertIsNotEnabled()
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
        rule.onNodeWithTag(UiTags.MARK_SENT_CONFIRM).performClick()
        app.waitUntil { app.desktop.session.withOutbox { it.list() }.isEmpty() }
        app.waitUntil { !target.exists() }
        assertFalse(target.exists())
    }
}
