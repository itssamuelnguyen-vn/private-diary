package app.privatediary.desktop.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule

/** 7d-D K14: a notice at the bottom of the writing area never covers the tags: the scrolling text ends above it. */
class EditorNoticeRoomTest {
    @get:Rule
    val rule = createComposeRule()

    private val state = EditorState(
        itemId = "a",
        draftState = DraftState.DRAFT,
        title = "",
        body = TextFieldValue(""),
        entryDate = LocalDate.of(2026, 12, 6),
        tzOffsetMin = 420,
        mood = null,
        favorite = false,
        tags = emptyList(),
    )

    private val actions =
        EditorActions(onChange = {}, onSetReady = {}, onDiscard = {}, onAddImages = {}, onRemoveImage = {})

    @Test
    fun `the writing area ends above the room a notice takes`() {
        rule.setContent {
            AppTheme(dark = false) {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    EditorPane(state, emptyMap(), focusMode = false, actions = actions, noticeRoom = 150.dp)
                }
            }
        }
        val pane = rule.onNodeWithTag(UiTags.EDITOR).getBoundsInRoot()
        val scroll = rule.onNodeWithTag(UiTags.EDITOR_SCROLL).getBoundsInRoot()
        assertTrue(scroll.bottom <= pane.bottom - 150.dp, "the text runs under the notice: $scroll in $pane")
    }
}
