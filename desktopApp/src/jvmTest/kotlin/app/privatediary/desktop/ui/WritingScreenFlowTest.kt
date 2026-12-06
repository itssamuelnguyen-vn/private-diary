package app.privatediary.desktop.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.theme.AppColors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.cancel
import org.junit.Rule

/**
 * The writing screen of docs/design/desktop-ui.md section 5 on the real app: the Draft | Ready buttons change the
 * state in the outbox, the two lists of the navigation filter the cards, "…" leads to the discard question (its
 * confirm button in `danger`).
 */
class WritingScreenFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.close()
    }

    private fun setUp() {
        val pw = randomPasswordText()
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
    }

    private fun stateInOutbox(title: String): DraftState? =
        app.desktop.session.withOutbox { s -> s.list().firstOrNull { it.title == title }?.state }

    private fun newDraft(title: String) {
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        // A draft already open stays until the new one replaces it (after its save): wait for the empty title.
        app.waitUntil { rule.onNodeWithTag(UiTags.TITLE).editableText().isEmpty() }
        rule.onNodeWithTag(UiTags.TITLE).performTextInput(title)
    }

    @Test
    fun `the Ready and Draft buttons move the draft between the two states`() {
        setUp()
        newDraft("Đi chợ")
        rule.onNodeWithTag(UiTags.SEGMENT_READY).performClick()
        app.waitUntil { stateInOutbox("Đi chợ") == DraftState.READY }
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).performClick()
        app.waitUntil { stateInOutbox("Đi chợ") == DraftState.DRAFT }
        assertEquals(DraftState.DRAFT, stateInOutbox("Đi chợ"))
    }

    @Test
    fun `Ready to send lists only the Ready drafts`() {
        setUp()
        newDraft("Nháp thôi")
        app.waitUntil { stateInOutbox("Nháp thôi") == DraftState.DRAFT }
        newDraft("Gửi đi")
        rule.onNodeWithTag(UiTags.SEGMENT_READY).performClick()
        app.waitUntil { stateInOutbox("Gửi đi") == DraftState.READY }
        val ids = app.desktop.session.withOutbox { s -> s.list().associate { it.title to it.itemId } }
        app.waitFor(UiTags.draftRow(ids.getValue("Nháp thôi")))

        rule.onNodeWithTag(UiTags.NAV_READY).performClick()
        rule.onNodeWithTag(UiTags.LIST_TITLE).assert(hasText(S.NAV_READY.text))
        rule.onAllNodes(hasTestTag(UiTags.draftRow(ids.getValue("Nháp thôi")))).assertCountEquals(0)
        rule.onAllNodes(hasTestTag(UiTags.draftRow(ids.getValue("Gửi đi")))).assertCountEquals(1)

        rule.onNodeWithTag(UiTags.NAV_ALL).performClick()
        rule.onNodeWithTag(UiTags.LIST_TITLE).assert(hasText(S.LIST_TITLE_ALL.text))
        rule.onAllNodes(hasTestTag(UiTags.draftRow(ids.getValue("Nháp thôi")))).assertCountEquals(1)
    }

    @Test
    fun `discarding goes through the more menu and still asks first`() {
        setUp()
        newDraft("Bỏ đi")
        app.waitUntil { stateInOutbox("Bỏ đi") != null }
        rule.onNodeWithTag(UiTags.MORE_MENU).performClick()
        app.waitFor(UiTags.DISCARD)
        rule.onNodeWithTag(UiTags.DISCARD).performClick()
        app.waitFor(UiTags.DISCARD_DIALOG)
        assertEquals(DraftState.DRAFT, stateInOutbox("Bỏ đi"))
        // It cannot be undone: the confirm button is `danger`, not the accent (docs/design/desktop-ui.md section 7).
        assertEquals(AppColors.Light.danger, rule.onNodeWithTag(UiTags.DISCARD_CONFIRM).fillColor())
        rule.onNodeWithTag(UiTags.DISCARD_CONFIRM).performClick()
        app.waitUntil { stateInOutbox("Bỏ đi") == null }
    }
}
