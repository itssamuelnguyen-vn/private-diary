package app.privatediary.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** SPEC 3.1: ids are UUIDv7 strings, sortable by creation time. */
class Uuid7Test {
    private var counter = 0

    /** Test fixture, not randomness: libsodium is not available in JVM unit tests. */
    private val bytes: (Int) -> ByteArray = { n -> ByteArray(n) { (counter++).toByte() } }

    @Test
    fun formatVersionAndVariant() {
        val id = Uuid7.generate(1_700_000_000_123L, bytes)
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(id), id)
        assertEquals("018bcfe5-687b", id.substring(0, 13), "48-bit big-endian millisecond timestamp")
    }

    @Test
    fun sortsByTimeAndDiffersWithinTheSameMillisecond() {
        val a = Uuid7.generate(1_000L, bytes)
        val b = Uuid7.generate(1_000L, bytes)
        val c = Uuid7.generate(2_000L, bytes)
        assertNotEquals(a, b)
        assertTrue(a < c && b < c)
    }
}
