package app.privatediary.ui.timeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** docs/design/android-ui.md section 5.3 (audit #7): the card excerpt never shows Markdown marks. */
class PlainExcerptTest {
    @Test
    fun `markdown marks are dropped and lines are joined`() {
        val body = listOf(
            "## Việc cần làm",
            "",
            "1. Tổng kết **quý IV**",
            "- [x] Đi chợ",
            "> Hạnh phúc là _giản dị_.",
            "---",
            "[link](https://x.y)",
        ).joinToString("\n")
        assertEquals("Việc cần làm Tổng kết quý IV Đi chợ Hạnh phúc là giản dị. link", PlainExcerpt.of(body))
    }

    @Test
    fun `a long body is cut at the limit with an ellipsis`() {
        val text = PlainExcerpt.of("ừ ".repeat(200))
        assertTrue(text.endsWith("…"))
        assertEquals(PlainExcerpt.MAX_CHARS + 1, text.codePointCount(0, text.length))
    }

    @Test
    fun `snake case words keep their underscores`() {
        assertEquals("file_name_v2 là tên", PlainExcerpt.of("file_name_v2 là tên"))
    }
}
