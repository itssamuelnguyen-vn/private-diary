package app.privatediary.desktop.outbox

import kotlin.test.Test
import kotlin.test.assertEquals

/** The excerpt of a draft in the outbox list (docs/design/desktop-ui.md section 5): plain text, no Markdown marks. */
class DraftExcerptTest {
    @Test
    fun `emphasis, code and strike marks are removed`() {
        val body = "Trời **se lạnh**, uống _cà phê_ `bên` ~~hồ~~."
        assertEquals("Trời se lạnh, uống cà phê bên hồ.", DraftExcerpt.of(body))
    }

    @Test
    fun `heading, quote, list and task markers are removed at the start of lines`() {
        val body = listOf("## Sáng", "> trích dẫn", "- một", "* hai", "+ ba", "1. bốn", "- [ ] việc", "- [x] xong")
            .joinToString("\n")
        assertEquals("Sáng trích dẫn một hai ba bốn việc xong", DraftExcerpt.of(body))
    }

    @Test
    fun `links keep their text and images are dropped`() {
        val body = "xem [bản đồ](https://example.org) ![ảnh](https://x/y.jpg) rồi đi"
        assertEquals("xem bản đồ rồi đi", DraftExcerpt.of(body))
    }

    @Test
    fun `line breaks and runs of spaces become one space`() {
        val body = listOf("  một", "", " hai \t\r", " ba  ").joinToString("\n")
        assertEquals("một hai ba", DraftExcerpt.of(body))
    }

    @Test
    fun `a long body is cut with an ellipsis without splitting a character`() {
        val body = "😀".repeat(DraftExcerpt.MAX_CHARS + 10)
        val excerpt = DraftExcerpt.of(body)
        assertEquals("😀".repeat(DraftExcerpt.MAX_CHARS) + "…", excerpt)
    }

    @Test
    fun `a short body is not cut`() {
        assertEquals("ngắn", DraftExcerpt.of("ngắn"))
    }

    @Test
    fun `an empty or mark-only body gives an empty excerpt`() {
        assertEquals("", DraftExcerpt.of(""))
        assertEquals("", DraftExcerpt.of(listOf("**", "> ", "- ").joinToString("\n")))
    }
}
