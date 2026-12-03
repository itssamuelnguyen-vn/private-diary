package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Review finding 4, SPEC 6.4 ("no TAG_FINAL: report an error, show nothing that was decrypted") and 6.7 (never use
 * data that is not fully authenticated): the whole-blob API returns plaintext only after TAG_FINAL authenticated and
 * nothing follows it. There is no `finish()` a caller could forget.
 */
class SecretStreamCipherTest {
    private val cipher = SecretStreamCipher(sodium)
    private val chunk = SecretStream.CHUNK_BYTES
    private val frame = SecretStream.CHUNK_BYTES + SecretStream.ABYTES

    private fun key() = sodium.randomBytes(SecretStream.KEY_BYTES)

    @Test
    fun roundTripAcrossChunkBoundaries() {
        val key = key()
        for (size in listOf(0, 1, chunk - 1, chunk, chunk + 1, 2 * chunk, 2 * chunk + 10)) {
            val plain = sodium.randomBytes(size)
            val data = cipher.encrypt(key, plain)
            val chunks = if (size == 0) 1 else (size + chunk - 1) / chunk
            assertEquals(SecretStream.HEADER_BYTES + size + chunks * SecretStream.ABYTES, data.size, "size $size")
            assertContentEquals(plain, cipher.decrypt(key, data), "size $size")
        }
    }

    @Test
    fun truncatedAtAChunkBoundaryIsReported() {
        val key = key()
        val data = cipher.encrypt(key, sodium.randomBytes(2 * chunk + 10))
        // Drop the final chunk, then also the second: every remaining chunk authenticates, but TAG_FINAL is missing.
        for (cut in listOf(SecretStream.HEADER_BYTES + 2 * frame, SecretStream.HEADER_BYTES + frame)) {
            assertFailsWith<CryptoException.TruncatedStream> { cipher.decrypt(key, data.copyOf(cut)) }
        }
        assertFailsWith<CryptoException.TruncatedStream> {
            cipher.decrypt(key, data.copyOf(SecretStream.HEADER_BYTES))
        }
        assertFailsWith<CryptoException.TruncatedStream> { cipher.decrypt(key, data.copyOf(10)) }
    }

    @Test
    fun truncatedInsideAChunkIsRejected() {
        val key = key()
        val data = cipher.encrypt(key, sodium.randomBytes(chunk + 100))
        for (cut in listOf(data.size - 1, SecretStream.HEADER_BYTES + frame - 1, SecretStream.HEADER_BYTES + 5)) {
            assertFailsWith<CryptoException>("cut $cut") { cipher.decrypt(key, data.copyOf(cut)) }
        }
    }

    @Test
    fun bytesAfterTheFinalChunkAreRejected() {
        val key = key()
        // Final chunk shorter than 64 KiB: appended bytes become part of it and break its tag.
        val short = cipher.encrypt(key, sodium.randomBytes(100))
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key, short + 0) }
        // Final chunk exactly 64 KiB: appended bytes form a new chunk after TAG_FINAL.
        val full = cipher.encrypt(key, sodium.randomBytes(chunk))
        assertFailsWith<CryptoException.StreamFormat> { cipher.decrypt(key, full + ByteArray(1)) }
        assertFailsWith<CryptoException.StreamFormat> {
            cipher.decrypt(key, full + full.copyOfRange(SecretStream.HEADER_BYTES, full.size))
        }
    }

    @Test
    fun wrongKeyFlippedBitAndWrongAdAreRejected() {
        val key = key()
        val ad = "attachment-${randomText(4)}".encodeToByteArray()
        val plain = sodium.randomBytes(chunk + 100)
        val data = cipher.encrypt(key, plain, ad)
        assertContentEquals(plain, cipher.decrypt(key, data, ad))
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key(), data, ad) }
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key, data, null) }
        assertFailsWith<CryptoException.AuthenticationFailed> {
            cipher.decrypt(key, data, "attachment-other".encodeToByteArray())
        }
        for (index in listOf(0, SecretStream.HEADER_BYTES, SecretStream.HEADER_BYTES + frame, data.size - 1)) {
            assertFailsWith<CryptoException.AuthenticationFailed>("index $index") {
                cipher.decrypt(key, data.withBitFlipped(index), ad)
            }
        }
    }

    @Test
    fun reorderedChunksAreRejected() {
        val key = key()
        val data = cipher.encrypt(key, sodium.randomBytes(2 * chunk + 10))
        val h = SecretStream.HEADER_BYTES
        val swapped = data.copyOfRange(0, h) + data.copyOfRange(h + frame, h + 2 * frame) +
            data.copyOfRange(h, h + frame) + data.copyOfRange(h + 2 * frame, data.size)
        assertFailsWith<CryptoException.AuthenticationFailed> { cipher.decrypt(key, swapped) }
    }

    @Test
    fun wrongKeySizeIsInvalidInput() {
        assertFailsWith<CryptoException.InvalidInput> { cipher.encrypt(ByteArray(16), ByteArray(1)) }
        assertFailsWith<CryptoException.InvalidInput> { cipher.decrypt(ByteArray(16), ByteArray(100)) }
    }

    /**
     * Blob = header || one TAG_FINAL chunk with AD, computed OUTSIDE this code (Python construction, decrypted by
     * PyNaCl). PUBLIC FIXTURE: key bytes 0xe0..0xff and header bytes 0x30..0x47 are not secrets (SPEC 6.7).
     */
    @Test
    fun decryptsIndependentBlob() {
        val key = hexBytes("e0e1e2e3e4e5e6e7e8e9eaebecedeeeff0f1f2f3f4f5f6f7f8f9fafbfcfdfeff")
        val blob = hexBytes(
            "303132333435363738393a3b3c3d3e3f40414243444546478c4d47224008f2a7de6d7396e9c4b7d623211ef09a4b3fce" +
                "a896832ff29b2d071632c7b4e8d47b29d02374c8ab246aab96ca8f",
        )
        assertContentEquals(
            "single final chunk, PUBLIC FIXTURE".encodeToByteArray(),
            cipher.decrypt(key, blob, "attachment-0002".encodeToByteArray()),
        )
    }
}
