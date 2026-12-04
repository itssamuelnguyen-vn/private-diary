package app.privatediary.shared.container

import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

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
    fun `keeps different names apart`() {
        assertNotEquals(TagNames.key("Gia đình"), TagNames.key("Gia dinh"))
    }
}
