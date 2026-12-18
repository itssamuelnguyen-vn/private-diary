package app.privatediary.desktop.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * The date button of the writing area's top bar (docs/design/desktop-ui.md section 5): it takes the room the bar
 * leaves, shows the long date whenever that fits and "CN, 6/12" only when it does not (owner's check 2026-12-06: the
 * long date was cut to "Th…" with room to spare).
 */
class EditorTopBarTest {
    @get:Rule
    val rule = createComposeRule()

    private val sunday = LocalDate.of(2026, 12, 6)
    private var width by mutableStateOf(900.dp)

    private val state = EditorState(
        itemId = "a",
        draftState = DraftState.DRAFT,
        title = "",
        body = TextFieldValue(""),
        entryDate = sunday,
        tzOffsetMin = 420,
        mood = null,
        favorite = false,
        tags = emptyList(),
    )

    private val actions = EditorActions(
        onChange = {},
        onSetReady = {},
        onDiscard = {},
        onAddImages = {},
        onRemoveImage = {},
    )

    private fun show(barWidth: Dp) {
        width = barWidth
        rule.setContent {
            AppTheme(dark = false) {
                Box(Modifier.requiredWidth(width)) { EditorTopBar(state, actions) }
            }
        }
    }

    /** Whether the label [text] is drawn whole: one line, not cut with "…". */
    private fun drawnWhole(text: String): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        val node = rule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.single()
        return layout.lineCount == 1 && !layout.isLineEllipsized(0)
    }

    @Test
    fun `the short label is the short weekday with day and month`() {
        assertEquals("CN, 6/12", DateLabels.short(sunday))
        assertEquals("T7, 5/12", DateLabels.short(sunday.minusDays(1)))
    }

    @Test
    fun `with room to spare the whole long date is shown`() {
        // The writing area of a 1280 dp window with the full navigation column: 1280 - 232 - 320.
        show(728.dp)
        val long = DateLabels.long(sunday)
        rule.onNodeWithTag(UiTags.DATE).assertTextEquals(long)
        assertTrue(drawnWhole(long), "the long date was cut")
    }

    @Test
    fun `without room for the long date the short one is shown whole`() {
        // The writing area of a 1024 dp window with the icon rail: 1024 - 64 - 320.
        show(640.dp)
        rule.onNodeWithTag(UiTags.DATE).assertTextEquals("CN, 6/12")
        assertTrue(drawnWhole("CN, 6/12"), "the short date was cut")
    }

    @Test
    fun `in the narrowest window the short date is still whole`() {
        // 7d-D K5: the smallest window (960 dp) with the icon rail: 960 - 64 - 320. The word count gives way.
        show(576.dp)
        rule.onNodeWithTag(UiTags.DATE).assertTextEquals("CN, 6/12")
        assertTrue(drawnWhole("CN, 6/12"), "the short date was cut")
    }

    @Test
    fun `the label follows the room when the window is resized`() {
        show(640.dp)
        rule.onNodeWithTag(UiTags.DATE).assertTextEquals("CN, 6/12")
        width = 900.dp
        rule.onNodeWithTag(UiTags.DATE).assertTextEquals(DateLabels.long(sunday))
        assertTrue(drawnWhole(DateLabels.long(sunday)), "the long date was cut")
    }
}
