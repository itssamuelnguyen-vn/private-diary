package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 6.7: a typed secret and its confirmation. A plain comparison stands in for libsodium here. */
class SameSecretTest {
    private val seen = mutableListOf<ByteArray>()
    private val plain = { x: ByteArray, y: ByteArray -> seen += x; seen += y; x.contentEquals(y) }

    @Test
    fun `the same text is the same, another is not, whatever the letters`() {
        assertTrue(sameSecret("Mật khẩu dài 1", "Mật khẩu dài 1", plain))
        assertFalse(sameSecret("Mật khẩu dài 1", "Mật khẩu dài 2", plain))
        assertTrue(sameSecret("", "", plain))
        // Same low byte (0x41), different high byte (0x01): both bytes of a UTF-16 unit are compared.
        assertFalse(sameSecret("A", "Ł", plain))
    }

    @Test
    fun `texts of different lengths are not compared at all`() {
        assertFalse(sameSecret("Mật khẩu dài 1", "Mật khẩu dài", plain))
        assertEquals(0, seen.size)
    }

    @Test
    fun `the copies made for the comparison are wiped`() {
        sameSecret("bí mật", "bí mật", plain)
        assertEquals(2, seen.size)
        assertTrue(seen.all { copy -> copy.all { it == 0.toByte() } })
    }
}
