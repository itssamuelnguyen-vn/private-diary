package app.privatediary.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FtsMatchTest {
    @Test
    fun `every word becomes a quoted string and all of them must match with an explicit AND`() {
        assertEquals(""""mot" AND "nhat" AND "ky" *""", EntryRepository.ftsMatch("mot nhat  ky"))
    }

    @Test
    fun `only the last word also matches as the start of a longer word`() {
        assertEquals(""""nha" *""", EntryRepository.ftsMatch("nha"))
        assertEquals(""""nha" AND "cu" *""", EntryRepository.ftsMatch("nha cu "))
    }

    @Test
    fun `a word without a letter or a digit is ignored`() {
        assertEquals(""""nhat" AND "ky" *""", EntryRepository.ftsMatch("nhat - ky ..."))
        assertNull(EntryRepository.ftsMatch("- +++ ?"))
    }

    @Test
    fun `quotes inside a word are dropped and blank input matches nothing`() {
        assertEquals(""""abc" *""", EntryRepository.ftsMatch("a\"b\"c"))
        assertNull(EntryRepository.ftsMatch("  \" "))
    }

    @Test
    fun `a d is also tried as đ because the index keeps đ`() {
        assertEquals("""("duong" * OR "đuong" *)""", EntryRepository.ftsMatch("duong"))
    }

    @Test
    fun `upper case D is tried both ways too`() {
        assertEquals("""("duong" * OR "đuong" *)""", EntryRepository.ftsMatch("DUONG"))
    }

    @Test
    fun `a typed đ also finds a plain d`() {
        assertEquals("""("dường" * OR "đường" *)""", EntryRepository.ftsMatch("Đường"))
    }

    @Test
    fun `each word is expanded on its own`() {
        assertEquals("""("di" OR "đi") AND "bien" *""", EntryRepository.ftsMatch("Di bien"))
    }

    @Test
    fun `only the first three d of a word are expanded`() {
        val variants = EntryRepository.ftsMatch("dddd")
            ?.removeSurrounding("(", ")")
            ?.split(" OR ")
            ?.map { it.removeSuffix(" *").removeSurrounding("\"") }
            ?.toSet()
        val expected = setOf("dddd", "ddđd", "dđdd", "dđđd", "đddd", "đdđd", "đđdd", "đđđd")
        assertEquals(expected, variants)
    }

    @Test
    fun `only the first ten words are searched and then the tenth is not the one being typed`() {
        val match = EntryRepository.ftsMatch((1..12).joinToString(" ") { "w$it" })
        assertEquals((1..10).joinToString(" AND ") { "\"w$it\"" }, match)
    }

    @Test
    fun `a word is cut to its first fifty characters`() {
        assertEquals("\"" + "a".repeat(50) + "\" *", EntryRepository.ftsMatch("a".repeat(60)))
    }

    @Test
    fun `a word is cut on whole code points`() {
        val emoji = "\uD83D\uDE00" // one code point, two UTF-16 chars
        assertEquals("\"" + "a".repeat(49) + emoji + "\" *", EntryRepository.ftsMatch("a".repeat(49) + emoji + emoji))
    }

    @Test
    fun `the worst case is ten words of eight strings each`() {
        val match = assertNotNull(EntryRepository.ftsMatch(List(10) { "d".repeat(60) }.joinToString(" ")))
        val words = match.split(" AND ")
        assertEquals(10, words.size)
        words.forEach { assertEquals(8, it.split(" OR ").size) }
        assertTrue(match.length < 5_000, "match is ${match.length} chars")
    }
}
