package app.privatediary.shared.container

import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** SPEC 5.4: the phone matches tag names with this key (NFC, then lower case), never with SQL COLLATE NOCASE. */
class TagNamesTest {
    @Test
    fun `gives the same key to a name in any case and either Unicode form`() {
        val composed = "Đà Lạt"
        val decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD)
        val key = TagNames.key(composed)
        assertEquals("đà lạt", key)
        for (other in listOf(decomposed, "đà lạt", "ĐÀ LẠT", Normalizer.normalize("ĐÀ LẠT", Normalizer.Form.NFD))) {
            assertEquals(key, TagNames.key(other), other)
        }
    }

    @Test
    fun `trims white space before building the key`() {
        assertEquals(TagNames.key("Việc"), TagNames.key(" \tviệc "))
    }

    @Test
    fun `a typed name has at most 64 characters, however they are written`() {
        val most = "Đ".repeat(64)
        assertFalse(TagNames.tooLong(most))
        assertFalse(TagNames.tooLong("  $most  "))
        assertFalse(TagNames.tooLong(Normalizer.normalize("ệ".repeat(64), Normalizer.Form.NFD)))
        assertFalse(TagNames.tooLong("😀".repeat(64)))
        assertTrue(TagNames.tooLong(most + "a"))
        assertTrue(TagNames.tooLong("😀".repeat(65)))
    }

    @Test
    fun `a backup takes names of up to 256 characters as written`() {
        assertFalse(TagNames.tooLongToCompare("a".repeat(256)))
        assertTrue(TagNames.tooLongToCompare("a".repeat(257)))
    }

    /** Unicode normalization of such a run of marks would take hours. */
    @Test
    fun `a very long text is refused at once`() {
        assertTrue(TagNames.tooLong("a" + "\u0301\u0323".repeat(4_000_000)))
    }

    @Test
    fun `keeps different names apart`() {
        assertNotEquals(TagNames.key("Gia đình"), TagNames.key("Gia dinh"))
    }
}
