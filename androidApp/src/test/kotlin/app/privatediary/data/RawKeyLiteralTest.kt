package app.privatediary.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SPEC 6.2: SQLCipher gets the derived key as a raw key literal `x'<64 hex>'` (no PBKDF2). */
class RawKeyLiteralTest {
    @Test
    fun rawKeyIsTheHexOfTheDerivedKeyAndTheDerivedKeyIsWiped() {
        var derived: ByteArray? = null
        // Fixture derivation (not cryptography): JVM tests have no libsodium; the real one is Kdf/pdsqlcph.
        val literal = DatabaseHolder.rawKeyLiteral(ByteArray(32)) {
            ByteArray(32) { i -> (i * 8 + 1).toByte() }.also { derived = it }
        }
        val text = literal.decodeToString()
        assertEquals(67, text.length)
        assertEquals("x'0109", text.substring(0, 6))
        assertEquals("f9'", text.substring(64))
        assertTrue(Regex("^x'[0-9a-f]{64}'$").matches(text))
        assertTrue(derived!!.all { it == 0.toByte() }, "the derived key must be wiped")
    }
}
