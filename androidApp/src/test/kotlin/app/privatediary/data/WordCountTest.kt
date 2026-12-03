package app.privatediary.data

import kotlin.test.Test
import kotlin.test.assertEquals

class WordCountTest {
    @Test
    fun countsWordsSeparatedByWhitespaceAndMarkdown() {
        assertEquals(0, wordCount(""))
        assertEquals(0, wordCount("  \n\t "))
        assertEquals(4, wordCount("Hôm nay trời đẹp"))
        assertEquals(3, wordCount("# Tiêu đề\n- mục"))
        assertEquals(5, wordCount("**đậm** _nghiêng_ và\n\nhai   dòng"))
    }
}
