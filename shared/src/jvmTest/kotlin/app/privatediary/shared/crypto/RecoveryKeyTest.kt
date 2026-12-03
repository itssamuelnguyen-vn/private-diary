package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** RFC 4648 Base32 (a text representation, not cryptography). */
class Base32Test {
    @Test
    fun rfc4648Vectors() {
        // PUBLIC FIXTURE: RFC 4648 section 10 vectors (padding removed).
        val vectors = mapOf(
            "" to "", "f" to "MY", "fo" to "MZXQ", "foo" to "MZXW6",
            "foob" to "MZXW6YQ", "fooba" to "MZXW6YTB", "foobar" to "MZXW6YTBOI",
        )
        for ((plain, encoded) in vectors) {
            assertEquals(encoded, Base32.encode(plain.encodeToByteArray()))
            assertContentEquals(plain.encodeToByteArray(), Base32.decode(encoded))
        }
    }

    @Test
    fun roundTripAllLengths() {
        for (n in 0..40) {
            val bytes = sodium.randomBytes(n)
            assertContentEquals(bytes, Base32.decode(Base32.encode(bytes)))
        }
    }

    @Test
    fun strictDecodingRejectsBadInput() {
        assertNull(Base32.decode("MZXW6YTB0I")) // '0' is not in the alphabet (RecoveryKey normalizes it)
        assertNull(Base32.decode("mzxw6ytboi")) // lowercase
        assertNull(Base32.decode("MZXW6YTBOI=")) // padding
        assertNull(Base32.decode("M")) // impossible length
        assertNull(Base32.decode("MZX"))
        assertNull(Base32.decode("MZXW6Y")) // 6 chars: impossible length
        assertNull(Base32.decode("MZXR")) // "fo" with non-zero trailing bits (not canonical)
    }
}

/** SPEC 4.1 and 6.2: 32-byte recovery key, 13 data groups + 1 check group, 4 characters each. */
class RecoveryKeyTest {
    @Test
    fun generatedKeyHas14GroupsOf4Base32Chars() {
        RecoveryKey.generate(sodium).use { key ->
            val groups = key.groups()
            assertEquals(14, groups.size)
            groups.forEach { g -> assertTrue(g.length == 4 && g.all { it in 'A'..'Z' || it in '2'..'7' }, g) }
            assertEquals(groups.joinToString(" "), key.toDisplayString())
        }
    }

    @Test
    fun checkGroupIsFirst4CharsOfBase32OfBlake2b() {
        RecoveryKey.generate(sodium).use { key ->
            val expected = Base32.encode(sodium.blake2b(32, key.bytes)).take(4)
            assertEquals(expected, key.groups().last())
        }
    }

    @Test
    fun parseRoundTripsAndToleratesSpacingCaseAndLookalikes() {
        repeat(20) {
            RecoveryKey.generate(sodium).use { key ->
                val shown = key.toDisplayString()
                val variants = listOf(
                    shown,
                    shown.replace(' ', '-'),
                    shown.lowercase(),
                    shown.replace(" ", ""),
                    "  " + shown.replace(" ", "\n") + "\t",
                    shown.replace('O', '0').replace('I', '1').replace('B', '8'),
                )
                for (v in variants) {
                    RecoveryKey.parse(v, sodium).use { parsed -> assertContentEquals(key.bytes, parsed.bytes) }
                }
            }
        }
    }

    @Test
    fun typosAreReportedBeforeAnyKeyDerivation() {
        val counting = CountingSodium()
        RecoveryKey.generate(sodium).use { key ->
            val compact = key.groups().joinToString("")
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            fun replaceAt(i: Int): String {
                val c = compact[i]
                val other = alphabet[(alphabet.indexOf(c) + 1) % alphabet.length]
                return compact.substring(0, i) + other + compact.substring(i + 1)
            }
            val typos = listOf(
                replaceAt(0), // first data group
                replaceAt(30),
                replaceAt(51), // last data character
                replaceAt(52), // check group
                replaceAt(55),
                compact.dropLast(1), // missing character
                compact + "A", // extra character
                compact.substring(0, 52), // check group dropped
                compact.replaceRange(10, 11, "9"), // unknown character
                compact.replaceRange(10, 11, "@"),
                "",
            )
            for (t in typos) {
                assertFailsWith<CryptoException.RecoveryKeyTypo>(t) { RecoveryKey.parse(t, counting) }
            }
        }
        assertEquals(0, counting.kdfCalls)
        assertEquals(0, counting.argon2Calls)
    }

    @Test
    fun closeWipesKeyBytes() {
        val key = RecoveryKey.generate(sodium)
        val bytes = key.bytes
        key.close()
        assertTrue(bytes.all { it == 0.toByte() })
    }
}

/** SPEC 6.1: every password is NFC-normalized before the KDF, never trimmed. */
class PasswordTest {
    // PUBLIC FIXTURE: Unicode sample text, not a real password.
    private val composed = "Nh\u1EADt k\u00FD" // precomposed: U+1EAD, U+00FD
    private val decomposed = "Nha\u0323\u0302t ky\u0301" // base letter + combining marks

    @Test
    fun composedAndDecomposedVietnameseGiveSameBytesAndKey() {
        val salt = sodium.randomBytes(Argon2id.SALT_BYTES)
        val argon = Argon2id(sodium)
        val suffix = randomText(4)
        val a = Password.fromChars(composed + suffix)
        val b = Password.fromChars(decomposed + suffix)
        assertContentEquals((composed + suffix).encodeToByteArray(), a.bytes)
        assertContentEquals(a.bytes, b.bytes)
        assertContentEquals(argon.deriveKey(a, salt, TEST_KDF), argon.deriveKey(b, salt, TEST_KDF))
    }

    @Test
    fun whitespaceIsNotTrimmed() {
        val text = randomText(6)
        Password.fromChars(text).use { plain ->
            Password.fromChars(" $text ").use { spaced ->
                assertEquals(plain.bytes.size + 2, spaced.bytes.size)
            }
        }
    }

    @Test
    fun closeWipesBytes() {
        val p = randomPassword()
        val bytes = p.bytes
        p.close()
        assertTrue(bytes.all { it == 0.toByte() })
    }
}

/** SPEC 6.1: secrets are compared with sodium_memcmp. */
class ConstantTimeTest {
    @Test
    fun equalityRules() {
        val a = sodium.randomBytes(32)
        assertTrue(secretEquals(a, a.copyOf(), sodium))
        assertTrue(!secretEquals(a, a.withBitFlipped(31), sodium))
        assertTrue(!secretEquals(a, a.copyOf(31), sodium))
        assertTrue(secretEquals(ByteArray(0), ByteArray(0), sodium))
    }
}
