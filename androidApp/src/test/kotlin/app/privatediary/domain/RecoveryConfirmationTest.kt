package app.privatediary.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** SPEC 4.1 step 4: re-type 2 randomly chosen groups of the 14. */
class RecoveryConfirmationTest {
    /** Plays back fixed bytes, so the selection is fully determined. */
    private fun bytes(vararg values: Int): (Int) -> ByteArray {
        val queue = ArrayDeque(values.map { it.toByte() })
        return { n -> ByteArray(n) { queue.removeFirst() } }
    }

    @Test
    fun picksTwoDistinctGroupsInRange() {
        val (a, b) = RecoveryConfirmation.pickTwoGroups(bytes(3, 3, 3, 200))
        assertEquals(3, a)
        assertNotEquals(a, b, "the same group twice must be redrawn")
        assertEquals(200 % 14, b)
    }

    @Test
    fun biasedBytesAreRejectedNotFolded() {
        // 252 = 14 * 18: bytes 252..255 would favour groups 0..3, so they are skipped.
        val (a, b) = RecoveryConfirmation.pickTwoGroups(bytes(252, 255, 5, 254, 13))
        assertEquals(5, a)
        assertEquals(13, b)
    }

    @Test
    fun normalizationMatchesTheParserRules() {
        assertEquals("ABCO", RecoveryConfirmation.normalize(" ab-c0 "))
        assertEquals("IBQZ", RecoveryConfirmation.normalize("1 8qz"))
    }

    @Test
    fun matchesUsesTheGivenConstantTimeComparison() {
        var compared = 0
        val equals = { a: ByteArray, b: ByteArray -> compared++; a.contentEquals(b) }
        assertTrue(RecoveryConfirmation.matches("ABCD", "abcd", equals))
        assertFalse(RecoveryConfirmation.matches("ABCD", "ABCE", equals))
        assertFalse(RecoveryConfirmation.matches("ABCD", "ABC", equals))
        assertEquals(2, compared, "a wrong length is rejected without comparing")
    }

    @Test
    fun inputRulesForTypedGroups() {
        // SPEC 6.2 input rules, the same as RecoveryKey.parse (checked with real libsodium in
        // RecoveryInputInstrumentedTest): spaces and '-' dropped, any case, 0→O, 1→I, 8→B.
        val equals = { a: ByteArray, b: ByteArray -> a.contentEquals(b) }
        for (typed in listOf("OIBQ", "oibq", "0ibq", "O1BQ", "OI8Q", "01 8q", "0-1-8-Q", " o\ti b q\n")) {
            assertTrue(RecoveryConfirmation.matches("OIBQ", typed, equals), typed)
        }
        for (typed in listOf("OIBR", "OIB", "OIBQQ", "OIBQ!", "ÔIBQ", "")) {
            assertFalse(RecoveryConfirmation.matches("OIBQ", typed, equals), typed)
        }
    }
}
