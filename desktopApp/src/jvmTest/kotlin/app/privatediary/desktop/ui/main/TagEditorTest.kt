package app.privatediary.desktop.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** SPEC 5.4 (phase 3f-1): the phone takes 50 tags in an entry, so the editor says so before anything is refused. */
@OptIn(ExperimentalTestApi::class)
class TagEditorTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(
        EditorState(
            itemId = null, draftState = DraftState.DRAFT, title = "", body = TextFieldValue(""),
            entryDate = LocalDate.of(2026, 12, 4), tzOffsetMin = 420, mood = null, favorite = false, tags = emptyList(),
        ),
    )

    private fun show(tags: Int) {
        state = state.copy(tags = List(tags) { "t$it" })
        rule.setContent {
            AppTheme(dark = false) {
                TagEditor(
                    state.tags,
                    refused = state.tagRefused,
                    onAdd = { state = state.apply(EditorChange.AddTag(it)) },
                    onRemove = { state = state.apply(EditorChange.RemoveTag(it)) },
                )
            }
        }
    }

    private fun type(text: String) {
        rule.onNodeWithTag(UiTags.TAG_INPUT).performTextInput(text)
        rule.onNodeWithTag(UiTags.TAG_INPUT).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
    }

    @Test
    fun `the tag after the 50th is refused at once, and what was typed stays`() {
        show(tags = TAGS_PER_DRAFT - 1)
        type("cuối")
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertDoesNotExist()
        type("thừa")
        assertEquals("cuối", state.tags.last())
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertTextEquals(S.TAG_LIMIT.format(TAGS_PER_DRAFT))
        rule.onNodeWithTag(UiTags.TAG_INPUT).assertTextEquals("thừa")
    }

    @Test
    fun `of several tags typed at once, the ones without room stay in the field`() {
        show(tags = TAGS_PER_DRAFT - 2)
        type("a, T0,b,c , d")
        assertEquals(listOf("a", "b"), state.tags.takeLast(2))
        rule.onNodeWithTag(UiTags.TAG_INPUT).assertTextEquals("c, d")
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertExists()
    }

    @Test
    fun `a tag the draft has already leaves the field, also when it is full`() {
        show(tags = TAGS_PER_DRAFT)
        rule.onNodeWithTag(UiTags.TAG_INPUT).performTextInput("T1")
        rule.onNodeWithTag(UiTags.TAG_INPUT).performKeyInput { pressKey(Key.Enter) }
        rule.runOnIdle { assertEquals("", tagsWithoutRoom(state.tags, "T1")) }
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertDoesNotExist()
    }

    @Test
    fun `a draft from before the limit says how many tags it has`() {
        show(tags = 53)
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertTextEquals(S.TAG_OVER_LIMIT.format(53, TAGS_PER_DRAFT))
        rule.runOnIdle { state = state.copy(tags = state.tags.take(TAGS_PER_DRAFT)) }
        rule.onNodeWithTag(UiTags.TAG_LIMIT).assertDoesNotExist()
    }
}
