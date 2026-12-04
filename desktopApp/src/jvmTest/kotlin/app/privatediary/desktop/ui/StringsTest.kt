package app.privatediary.desktop.ui

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** CONVENTION 3.1, SPEC 1.4: every UI string exists in Vietnamese (default) and English, with the same placeholders. */
class StringsTest {
    private val vi = Strings.load(Locale.forLanguageTag("vi"))
    private val en = Strings.load(Locale.ENGLISH)
    private val placeholder = Regex("%[sd]")

    @Test
    fun `both bundles hold exactly the keys of S`() {
        val keys = S.entries.map { it.key }.toSet()
        assertEquals(keys, vi.keySet())
        assertEquals(keys, en.keySet())
    }

    @Test
    fun `placeholders match between the languages`() {
        for (s in S.entries) {
            val a = placeholder.findAll(vi.getString(s.key)).map { it.value }.toList()
            val b = placeholder.findAll(en.getString(s.key)).map { it.value }.toList()
            assertEquals(a, b, s.key)
        }
    }

    @Test
    fun `Vietnamese is the default`() {
        assertEquals("Nhật Ký", S.APP_TITLE.text)
        assertEquals("12 từ", S.WORD_COUNT.format(12))
    }
}
