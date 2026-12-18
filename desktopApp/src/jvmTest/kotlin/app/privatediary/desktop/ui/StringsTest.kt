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

    @Test
    fun `english counts use the singular for one`() {
        try {
            Strings.use("en")
            assertEquals("1 photo", S.IMAGE_COUNT.plural(1))
            assertEquals("2 photos", S.IMAGE_COUNT.plural(2))
            assertEquals("1 word", S.WORD_COUNT.plural(1))
        } finally {
            Strings.use("vi")
        }
    }

    @Test
    fun `every singular form exists in both languages`() {
        val ones = S.entries.filter { it.key.endsWith("_one") }
        assertEquals(9, ones.size)
        for (one in ones) assertEquals(true, S.entries.any { it.key == one.key.removeSuffix("_one") }, one.key)
    }

    @Test
    fun `the last second of a lockout is singular in English`() {
        // Review PR #154 I2: not "1 seconds".
        try {
            Strings.use("en")
            assertEquals("Too many wrong attempts. Try again in 1 second.", lockoutText(1_000L))
            assertEquals("Too many wrong attempts. Try again in 29 seconds.", lockoutText(29_000L))
        } finally {
            Strings.use("vi")
        }
    }

    @Test
    fun `month labels follow the language`() {
        val date = java.time.LocalDate.of(2026, 12, 13)
        assertEquals("THÁNG 12, 2026", app.privatediary.desktop.ui.main.DateLabels.month(date))
        try {
            Strings.use("en")
            assertEquals("DECEMBER 2026", app.privatediary.desktop.ui.main.DateLabels.month(date))
        } finally {
            Strings.use("vi")
        }
    }
}
