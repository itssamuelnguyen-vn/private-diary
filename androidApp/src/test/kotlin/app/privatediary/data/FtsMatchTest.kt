package app.privatediary.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FtsMatchTest {
    @Test
    fun `every word becomes a quoted string and all of them must match with an explicit AND`() {
        assertEquals(""""nhat" AND "ky"""", EntryRepository.ftsMatch("nhat  ky"))
    }

    @Test
    fun `quotes inside a word are dropped and blank input matches nothing`() {
        assertEquals(""""abc"""", EntryRepository.ftsMatch("a\"b\"c"))
        assertNull(EntryRepository.ftsMatch("  \" "))
    }

    @Test
    fun `a d is also tried as đ because the index keeps đ`() {
        assertEquals("""("duong" OR "đuong")""", EntryRepository.ftsMatch("duong"))
    }

    @Test
    fun `upper case D is tried both ways too`() {
        assertEquals("""("duong" OR "đuong")""", EntryRepository.ftsMatch("DUONG"))
    }

    @Test
    fun `a typed đ also finds a plain d`() {
        assertEquals("""("dường" OR "đường")""", EntryRepository.ftsMatch("Đường"))
    }

    @Test
    fun `each word is expanded on its own`() {
        assertEquals("""("di" OR "đi") AND "bien"""", EntryRepository.ftsMatch("Di bien"))
    }

    @Test
    fun `only the first three d of a word are expanded`() {
        val variants = EntryRepository.ftsMatch("dddd")
            ?.removeSurrounding("(", ")")
            ?.split(" OR ")
            ?.map { it.removeSurrounding("\"") }
            ?.toSet()
        val expected = setOf("dddd", "ddđd", "dđdd", "dđđd", "đddd", "đdđd", "đđdd", "đđđd")
        assertEquals(expected, variants)
    }
}
