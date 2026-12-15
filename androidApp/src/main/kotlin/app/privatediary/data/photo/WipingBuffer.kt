package app.privatediary.data.photo

import app.privatediary.domain.PhotoException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max

/**
 * An in-memory output for plaintext images (SPEC 6.6, phase 3a): unlike `ByteArrayOutputStream`, every array it
 * outgrows is wiped, and [wipe] clears what it holds. Not thread-safe.
 */
internal class WipingBuffer(initialSize: Int) : OutputStream() {
    private var buf = ByteArray(initialSize.coerceAtLeast(MIN_SIZE))
    private var count = 0

    val size: Int get() = count

    override fun write(b: Int) {
        grow(1)
        buf[count++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        grow(len)
        System.arraycopy(b, off, buf, count, len)
        count += len
    }

    /** A copy of the bytes written; this buffer is wiped. Security: the caller wipes the copy. */
    fun takeBytes(): ByteArray = buf.copyOf(count).also { wipe() }

    fun wipe() {
        buf.fill(0)
        count = 0
    }

    private fun grow(more: Int) {
        if (count + more <= buf.size) return
        val bigger = buf.copyOf(max(buf.size * 2, count + more))
        buf.fill(0)
        buf = bigger
    }

    companion object {
        private const val MIN_SIZE = 1024
        private const val CHUNK = 64 * 1024

        /**
         * Reads [input] to its end, at most [maxBytes]. Throws [PhotoException.TooLarge] past it; every buffer used
         * is wiped, also when this throws. Security: the caller wipes the result.
         */
        fun readAll(input: InputStream, maxBytes: Int): ByteArray {
            val out = WipingBuffer(CHUNK)
            val chunk = ByteArray(CHUNK)
            try {
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (out.size.toLong() + n > maxBytes) throw PhotoException.TooLarge()
                    out.write(chunk, 0, n)
                }
                return out.takeBytes()
            } finally {
                chunk.fill(0)
                out.wipe()
            }
        }
    }
}
