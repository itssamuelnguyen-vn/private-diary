package app.privatediary.ui.search

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import app.privatediary.data.MATCH_END
import app.privatediary.data.MATCH_START
import app.privatediary.ui.timeline.PlainExcerpt
import kotlin.test.Test
import kotlin.test.assertEquals

/** SPEC 4.7: matches are highlighted, and the marks themselves are never shown. */
class SnippetTextTest {
    private val style = SpanStyle(fontWeight = FontWeight.Bold)

    private fun mark(text: String) = "$MATCH_START$text$MATCH_END"

    private fun AnnotatedString.highlighted() = spanStyles.map { text.substring(it.start, it.end) }

    @Test
    fun `every match is highlighted and the marks are gone`() {
        val shown = snippetText("…ghi ${mark("nhật")} ${mark("ký")} mỗi ngày", style)
        assertEquals("…ghi nhật ký mỗi ngày", shown.text)
        assertEquals(listOf("nhật", "ký"), shown.highlighted())
    }

    @Test
    fun `text without marks stays as it is`() {
        val shown = snippetText("không có gì", style)
        assertEquals("không có gì", shown.text)
        assertEquals(emptyList(), shown.highlighted())
    }

    @Test
    fun `a mark without its pair neither fails nor shows`() {
        assertEquals(listOf("cut"), snippetText("a ${MATCH_START}cut", style).highlighted())
        val lone = snippetText("a${MATCH_END}b$MATCH_START", style)
        assertEquals("ab", lone.text)
        assertEquals(emptyList(), lone.highlighted())
        assertEquals("", snippetText("$MATCH_START$MATCH_END", style).text)
    }

    @Test
    fun `the marks survive the removal of Markdown`() {
        val shown = snippetText(PlainExcerpt.of("## Một **${mark("ngày")}** vui\n- _${mark("ngày")}_ mai"), style)
        assertEquals("Một ngày vui ngày mai", shown.text)
        assertEquals(listOf("ngày", "ngày"), shown.highlighted())
    }
}
