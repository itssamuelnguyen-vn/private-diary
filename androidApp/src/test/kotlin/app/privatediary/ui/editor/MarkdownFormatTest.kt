package app.privatediary.ui.editor

import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals

/** SPEC 4.4 toolbar: bold, italic, heading, list, checklist, quote, rule. */
class MarkdownFormatTest {
    private fun sel(start: Int, end: Int = start) = TextRange(start, end)

    @Test
    fun wrapSelectionAndUnwrapAgain() {
        val bold = MarkdownFormat.wrap("hôm nay đẹp", sel(4, 7), "**")
        assertEquals("hôm **nay** đẹp", bold.text)
        assertEquals(sel(6, 9), bold.selection, "the same words stay selected")
        val plain = MarkdownFormat.wrap(bold.text, bold.selection, "**")
        assertEquals("hôm nay đẹp", plain.text)
        assertEquals(sel(4, 7), plain.selection)
    }

    @Test
    fun wrapWithoutSelectionPutsTheCursorBetweenTheMarkers() {
        val e = MarkdownFormat.wrap("ab", sel(1), "_")
        assertEquals("a__b", e.text)
        assertEquals(sel(2), e.selection)
    }

    @Test
    fun linePrefixTogglesEveryLineOfTheSelection() {
        val text = "một\nhai\nba"
        val listed = MarkdownFormat.linePrefix(text, sel(1, 6), "- ")
        assertEquals("- một\n- hai\nba", listed.text)
        val back = MarkdownFormat.linePrefix(listed.text, sel(3, 9), "- ")
        assertEquals(text, back.text)
        assertEquals("- [ ] việc", MarkdownFormat.linePrefix("việc", sel(0), "- [ ] ").text)
        assertEquals("> trích", MarkdownFormat.linePrefix("trích", sel(2), "> ").text)
        assertEquals("# Tiêu đề", MarkdownFormat.linePrefix("Tiêu đề", sel(3), "# ").text)
    }

    @Test
    fun ruleGoesOnItsOwnLine() {
        assertEquals(listOf("a", "", "---", "", "b").joinToString("\n"), MarkdownFormat.rule("ab", sel(1)).text)
        assertEquals("---\n\n", MarkdownFormat.rule("", sel(0)).text)
    }
}
