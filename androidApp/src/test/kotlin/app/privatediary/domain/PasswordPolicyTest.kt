package app.privatediary.domain

import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 4.1 step 2: at least 10 characters and a zxcvbn score of at least 3. */
class PasswordPolicyTest {
    private fun randomPassphrase(): String {
        // Random, never hard-coded (SPEC 6.7); java.util.Random is banned, SecureRandom is fine in a test.
        val r = SecureRandom()
        return (1..20).map { 'a' + r.nextInt(26) }.joinToString("")
    }

    @Test
    fun lengthIsCountedInNfcCodePoints() {
        val policy = PasswordPolicy(scorer = { 4 })
        // PUBLIC FIXTURE (length only): 10 Vietnamese letters typed decomposed (base + combining mark).
        val decomposed = "a\u0306\u0301a\u0306\u0301a\u0306\u0301a\u0306\u0301a\u0306\u0301" +
            "a\u0306\u0301a\u0306\u0301a\u0306\u0301a\u0306\u0301a\u0306\u0301"
        assertEquals(10, policy.evaluate(decomposed).length)
        assertTrue(policy.evaluate(decomposed).acceptable)
        assertFalse(policy.evaluate(decomposed.dropLast(3)).acceptable) // one whole letter (base + 2 marks) less
    }

    @Test
    fun scoreBelowThreeIsRejectedEvenIfLong() {
        val policy = PasswordPolicy(scorer = { 2 })
        assertFalse(policy.evaluate(randomPassphrase()).acceptable)
        assertTrue(PasswordPolicy(scorer = { 3 }).evaluate(randomPassphrase()).acceptable)
    }

    @Test
    fun realZxcvbnRejectsCommonPasswordsAndAcceptsRandomPassphrases() {
        val policy = PasswordPolicy()
        // PUBLIC FIXTURE: well-known weak passwords, never used as a real password.
        for (weak in listOf("1234567890", "password123", "qwertyuiop")) {
            assertFalse(policy.evaluate(weak).acceptable, weak)
        }
        assertTrue(policy.evaluate(randomPassphrase()).acceptable)
    }

    @Test
    fun emptyIsNotAcceptable() {
        assertFalse(PasswordPolicy().evaluate("").acceptable)
    }

    @Test
    fun `the confirmation goes through the constant-time comparison, never plain equality`() {
        val calls = mutableListOf<Pair<ByteArray, ByteArray>>()
        val policy = PasswordPolicy(equal = { a, b -> calls += a to b; a.contentEquals(b) })
        // TEST FIXTURE ONLY — not a real secret
        assertTrue(policy.matches("kiwi-thuyen-gio-den-92", "kiwi-thuyen-gio-den-92"))
        assertFalse(policy.matches("kiwi-thuyen-gio-den-92", "kiwi-thuyen-gio-den-93"))
        assertFalse(policy.matches("", ""))
        assertFalse(policy.matches("kiwi", "kiwi-thuyen"))
        assertEquals(2, calls.size)
    }
}
