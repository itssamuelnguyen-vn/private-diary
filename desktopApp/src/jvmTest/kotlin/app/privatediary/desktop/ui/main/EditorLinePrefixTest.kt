package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.DraftState
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * H, bulleted list, task list and quote of the format bar (docs/design/desktop-ui.md section 5): a prefix on every
 * selected line; when every selected line has it already, the same button removes it.
 */
class EditorLinePrefixTest {
    private fun editor(text: String, selection: TextRange, preview: Boolean = false) = EditorState(
        itemId = "id", draftState = DraftState.DRAFT, title = "", body = TextFieldValue(text, selection),
        entryDate = LocalDate.of(2026, 12, 5), tzOffsetMin = 420, mood = null, favorite = false, tags = emptyList(),
        preview = preview,
    )

    private fun EditorState.line(kind: EditorChange.Line) = apply(kind)

    @Test
    fun `each button puts its prefix on the line of the cursor and marks the draft unsaved`() {
        val expected = mapOf(
            EditorChange.Line.HEADING to "## sáng",
            EditorChange.Line.BULLETS to "- sáng",
            EditorChange.Line.TASKS to "- [ ] sáng",
            EditorChange.Line.QUOTE to "> sáng",
        )
        for ((kind, text) in expected) {
            val after = editor("sáng", TextRange(2)).line(kind)
            assertEquals(text, after.body.text, kind.name)
            assertEquals(SaveStatus.UNSAVED, after.saveStatus)
        }
    }

    @Test
    fun `every selected line gets the prefix`() {
        val after = editor("một\nhai\nba", TextRange(0, 7)).line(EditorChange.Line.BULLETS)
        assertEquals("- một\n- hai\nba", after.body.text)
    }

    @Test
    fun `pressing again when every selected line has it removes it`() {
        val once = editor("một\nhai", TextRange(0, 7)).line(EditorChange.Line.QUOTE)
        assertEquals("> một\n> hai", once.body.text)
        val twice = once.line(EditorChange.Line.QUOTE)
        assertEquals("một\nhai", twice.body.text)
    }

    @Test
    fun `lines that lack the prefix get it, lines that have it keep it`() {
        val after = editor("- một\nhai", TextRange(0, 9)).line(EditorChange.Line.BULLETS)
        assertEquals("- một\n- hai", after.body.text)
    }

    @Test
    fun `the cursor moves with its line`() {
        val after = editor("sáng", TextRange(4)).line(EditorChange.Line.TASKS)
        assertEquals(TextRange(10), after.body.selection)
    }

    @Test
    fun `nothing changes in preview`() {
        val before = editor("sáng", TextRange(0), preview = true)
        assertSame(before, before.line(EditorChange.Line.HEADING))
    }
}
