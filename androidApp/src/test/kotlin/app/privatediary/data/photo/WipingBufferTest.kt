package app.privatediary.data.photo

import app.privatediary.domain.PhotoException
import java.io.ByteArrayInputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    fun `taking the bytes leaves the buffer empty`() {
        val buffer = WipingBuffer(4)
        buffer.write(ByteArray(3_000) { 5 }, 0, 3_000)
        assertEquals(3_000, buffer.takeBytes().size)
        assertEquals(0, buffer.size)
        assertEquals(0, buffer.takeBytes().size)
    }
}
