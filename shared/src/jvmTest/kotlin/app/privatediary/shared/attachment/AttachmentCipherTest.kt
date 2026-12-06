package app.privatediary.shared.attachment

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.sodium
import app.privatediary.shared.crypto.withBitFlipped
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * SPEC 3.4, 6.4: the encrypted attachment file `"PDAT" | version 1 | secretstream header | chunks`, first-chunk AD =
 * attachment id. Every way a file can be wrong (key, id, any byte, cut, extended) throws and returns nothing.
 */
class AttachmentCipherTest {
    private val cipher = AttachmentCipher(sodium)
    private val id = "0193a000-0000-7000-8000-00000000b001"

    private fun key() = sodium.randomBytes(AttachmentCipher.KEY_BYTES)

    private fun file(size: Int = 70_000, key: ByteArray = key()): Pair<ByteArray, ByteArray> {
        val plaintext = sodium.randomBytes(size)
        return plaintext to cipher.encrypt(key, id, plaintext)
    }

    @Test
    fun `a file round-trips for sizes around the chunk boundary`() {
        val key = key()
        val chunk = SecretStream.CHUNK_BYTES
        for (size in listOf(0, 1, chunk - 1, chunk, chunk + 1, 200_000)) {
            val plaintext = sodium.randomBytes(size)
            val encrypted = cipher.encrypt(key, id, plaintext)
            assertContentEquals(plaintext, cipher.decrypt(key, id, encrypted), "size $size")
        }
    }

    @Test
    fun `the file starts with PDAT and version 1 and has the expected length`() {
        val (_, encrypted) = file(size = SecretStream.CHUNK_BYTES + 10)
        assertContentEquals("PDAT".encodeToByteArray(), encrypted.copyOfRange(0, 4))
        assertEquals(1, encrypted[4].toInt())
        val plaintext = SecretStream.CHUNK_BYTES + 10
        val chunks = 2
        assertEquals(5 + SecretStream.HEADER_BYTES + plaintext + chunks * SecretStream.ABYTES, encrypted.size)
    }

    @Test
    fun `the same image encrypted twice gives two different files`() {
        val key = key()
        val plaintext = sodium.randomBytes(1000)
        assertFalse(cipher.encrypt(key, id, plaintext).contentEquals(cipher.encrypt(key, id, plaintext)))
    }

    @Test
    fun `a wrong key is rejected`() {
        val (_, encrypted) = file()
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key(), id, encrypted) }
    }

    @Test
    fun `a file opened as another attachment is rejected`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        assertFailsWith<CryptoException.AuthenticationFailed> {
            cipher.decrypt(key, "0193a000-0000-7000-8000-00000000b002", encrypted)
        }
    }

    @Test
    fun `a changed magic or version is rejected before decrypting`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        for (index in 0..4) {
            assertFailsWith<CryptoException.StreamFormat>("byte $index") {
                cipher.decrypt(key, id, encrypted.withBitFlipped(index))
            }
        }
    }

    @Test
    fun `a flipped bit in the stream header or any chunk is rejected`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        val header = 5
        val secondChunk = header + SecretStream.HEADER_BYTES + SecretStream.CHUNK_BYTES + SecretStream.ABYTES
        for (index in listOf(header, header + 23, header + 24, header + 1000, secondChunk, encrypted.size - 1)) {
            assertFailsWith<CryptoException.AuthenticationFailed>("byte $index") {
                cipher.decrypt(key, id, encrypted.withBitFlipped(index, bit = index % 8))
            }
        }
    }

    @Test
    fun `a file without its final chunk is reported as truncated`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        val firstChunkOnly = 5 + SecretStream.HEADER_BYTES + SecretStream.CHUNK_BYTES + SecretStream.ABYTES
        assertFailsWith<CryptoException.TruncatedStream> { cipher.decrypt(key, id, encrypted.copyOf(firstChunkOnly)) }
        assertFailsWith<CryptoException.TruncatedStream> {
            cipher.decrypt(key, id, encrypted.copyOf(5 + SecretStream.HEADER_BYTES))
        }
    }

    @Test
    fun `a file cut inside a chunk or shorter than its prefix is rejected`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        assertFailsWith<CryptoException.AuthenticationFailed>("cut inside the last chunk") {
            cipher.decrypt(key, id, encrypted.copyOf(encrypted.size - 5))
        }
        for (size in listOf(0, 3)) {
            assertFailsWith<CryptoException.StreamFormat>("$size bytes") {
                cipher.decrypt(key, id, encrypted.copyOf(size))
            }
        }
        for (size in listOf(5, 20)) {
            assertFailsWith<CryptoException.TruncatedStream>("$size bytes") {
                cipher.decrypt(key, id, encrypted.copyOf(size))
            }
        }
    }

    @Test
    fun `bytes after the final chunk are rejected`() {
        val key = key()
        val (_, encrypted) = file(key = key)
        // The extra bytes join the last frame, which then no longer authenticates.
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key, id, encrypted + byteArrayOf(0)) }
        val lastBytes = encrypted.copyOfRange(encrypted.size - 40, encrypted.size)
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key, id, encrypted + lastBytes) }
    }

    @Test
    fun `an image larger than 32 MiB is refused when encrypting and a file that large when decrypting`() {
        val key = key()
        val tooBig = ByteArray(AttachmentCipher.MAX_PLAINTEXT_BYTES + 1)
        assertFailsWith<CryptoException.InvalidInput> { cipher.encrypt(key, id, tooBig) }
        val (_, small) = file(size = 10, key = key)
        val hugeFile = small.copyOf(AttachmentCipher.maxFileBytes() + 1)
        assertFailsWith<CryptoException.StreamFormat> { cipher.decrypt(key, id, hugeFile) }
    }

    @Test
    fun `a key of the wrong size or an empty id is refused`() {
        assertFailsWith<CryptoException.InvalidInput> { cipher.encrypt(ByteArray(16), id, ByteArray(1)) }
        assertFailsWith<CryptoException.InvalidInput> { cipher.encrypt(key(), "", ByteArray(1)) }
        val key = key()
        val (_, encrypted) = file(key = key)
        assertFailsWith<CryptoException.InvalidInput> { cipher.decrypt(ByteArray(31), id, encrypted) }
        assertFailsWith<CryptoException.InvalidInput> { cipher.decrypt(key, "", encrypted) }
    }
}
