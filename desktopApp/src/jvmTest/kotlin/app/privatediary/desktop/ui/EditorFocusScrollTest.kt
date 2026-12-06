package app.privatediary.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import app.privatediary.desktop.randomPasswordText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import org.junit.Rule

/**
 * The writing area when the draft changes (owner's checks 2026-12-06): a new draft (Ctrl+N or "Bài mới") gives the
 * keyboard focus to its title, so what the user types next is not lost; every opened or new draft starts scrolled to
 * the top instead of where the previous one was.
 */
@OptIn(ExperimentalTestApi::class)
class EditorFocusScrollTest {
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

    private fun title() = rule.onNodeWithTag(UiTags.TITLE).editableText()

    private fun savedId(title: String): String? =
        app.desktop.session.withOutbox { s -> s.list().firstOrNull { it.title == title }?.itemId }

    /** A saved draft named [title] with a body long enough to scroll; returns its id. */
    private fun longDraft(title: String): String {
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        app.waitUntil { title().isEmpty() }
        rule.onNodeWithTag(UiTags.TITLE).performTextInput(title)
        rule.onNodeWithTag(UiTags.BODY).performTextInput((1..LINES).joinToString("\n") { "Dòng $it" })
        rule.onNodeWithTag(UiTags.BODY).ctrl(Key.S)
        app.waitUntil { savedId(title) != null }
        return checkNotNull(savedId(title))
    }

    private fun scrollPosition(): Float = rule.onNodeWithTag(UiTags.EDITOR_SCROLL).fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrollDown() {
        rule.onNodeWithTag(UiTags.EDITOR_SCROLL).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, SCROLL) }
        rule.waitForIdle()
        assertTrue(scrollPosition() > 0f, "the draft did not scroll")
    }

    private fun SemanticsNodeInteraction.ctrl(key: Key) =
        performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

    @Test
    fun `Ctrl+N gives the keyboard focus to the title of the new draft`() {
        setUp()
        longDraft("Bài cũ")
        rule.onNodeWithTag(UiTags.BODY).ctrl(Key.N)
        app.waitUntil { title().isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithTag(UiTags.TITLE).assertIsFocused()
    }

    @Test
    fun `the new draft button gives the keyboard focus to the title`() {
        setUp()
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.waitForIdle()
        rule.onNodeWithTag(UiTags.TITLE).assertIsFocused()
    }

    @Test
    fun `a new draft starts at the top, not where the previous draft was scrolled`() {
        setUp()
        longDraft("Dài")
        scrollDown()
        rule.onNodeWithTag(UiTags.BODY).ctrl(Key.N)
        app.waitUntil { title().isEmpty() }
        rule.waitForIdle()
        assertEquals(0f, scrollPosition())
    }

    @Test
    fun `opening another draft starts at the top, and so does opening the first one again`() {
        setUp()
        val first = longDraft("Thứ nhất")
        val second = longDraft("Thứ hai")
        scrollDown()
        rule.onNodeWithTag(UiTags.draftRow(first)).performClick()
        app.waitUntil { title() == "Thứ nhất" }
        rule.waitForIdle()
        assertEquals(0f, scrollPosition())
        scrollDown()
        rule.onNodeWithTag(UiTags.draftRow(second)).performClick()
        app.waitUntil { title() == "Thứ hai" }
        rule.waitForIdle()
        assertEquals(0f, scrollPosition())
    }

    private companion object {
        const val LINES = 80
        const val SCROLL = 2_000f
    }
}
