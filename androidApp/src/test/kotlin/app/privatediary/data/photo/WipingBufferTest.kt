package app.privatediary.data.photo

import app.privatediary.domain.PhotoException
import java.io.ByteArrayInputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** SPEC 4.4 (phase 3a): a picked photo is read into RAM only, at most 64 MiB, with every buffer it outgrows wiped. */
class WipingBufferTest {
    @Test
    fun `a document is read whole`() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        assertContentEquals(data, WipingBuffer.readAll(ByteArrayInputStream(data), 200_000))
    }

    @Test
    fun `a document one byte over the limit is refused`() {
        assertFailsWith<PhotoException.TooLarge> {
            WipingBuffer.readAll(ByteArrayInputStream(ByteArray(1_001)), 1_000)
        }
    }

    @Test
    fun `the stated size is only a hint`() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        for (expected in listOf(200_000L, 10L, 250_000L, -1L, 0L)) {
            assertContentEquals(data, WipingBuffer.readAll(ByteArrayInputStream(data), 300_000, expected), "$expected")
        }
        assertFailsWith<PhotoException.TooLarge> {
            WipingBuffer.readAll(ByteArrayInputStream(data), 199_999, expected = 10)
        }
    }

    @Test
    fun `a document said to be too large is refused before it is read`() {
        val input = ByteArrayInputStream(ByteArray(10))
        assertFailsWith<PhotoException.TooLarge> { WipingBuffer.readAll(input, 1_000, expected = 1_001) }
        assertEquals(10, input.available(), "it was read")
    }

    @Test
    fun `a full buffer hands over its array instead of copying it, and forgets it`() {
        val buffer = WipingBuffer(3_000)
        buffer.write(ByteArray(3_000) { 5 }, 0, 3_000)
        val array = buffer.array
        val taken = buffer.takeBytes()
        assertSame(array, taken, "a second copy of a photo of up to 64 MiB")
        buffer.wipe()
        assertTrue(taken.all { it == 5.toByte() }, "wiping the buffer wiped what it had handed over")
    }

    @Test
    fun `taking the bytes leaves the buffer empty`() {
        val buffer = WipingBuffer(4)
        buffer.write(ByteArray(3_000) { 5 }, 0, 3_000)
        assertEquals(3_000, buffer.takeBytes().size)
        assertEquals(0, buffer.size)
        assertEquals(0, buffer.takeBytes().size)
    }
}
