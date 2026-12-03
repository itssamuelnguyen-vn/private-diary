package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 6.1 (64 KiB chunks, TAG_FINAL) and 10.1 group "Secretstream". */
class SecretStreamTest {
    private val chunk = SecretStream.CHUNK_BYTES

    private class Encrypted(val key: ByteArray, val header: ByteArray, val chunks: List<ByteArray>)

    private fun encrypt(plainChunks: List<ByteArray>, firstAd: ByteArray? = null): Encrypted {
        val key = sodium.randomBytes(SecretStream.KEY_BYTES)
        SecretStreamEncryptor(key, sodium).use { enc ->
            val out = plainChunks.mapIndexed { i, c ->
                enc.push(c, isFinal = i == plainChunks.lastIndex, ad = if (i == 0) firstAd else null)
            }
            return Encrypted(key, enc.header, out)
        }
    }

    private fun decryptAll(e: Encrypted, chunks: List<ByteArray> = e.chunks, firstAd: ByteArray? = null): ByteArray {
        SecretStreamDecryptor(e.key, e.header, sodium).use { dec ->
            var out = ByteArray(0)
            chunks.forEachIndexed { i, c -> out += dec.pull(c, ad = if (i == 0) firstAd else null) }
            dec.finish()
            return out
        }
    }

    @Test
    fun roundTripEmptyExactChunkAndSeveralChunks() {
        for (sizes in listOf(listOf(0), listOf(chunk), listOf(chunk, chunk, 10), listOf(5, 7))) {
            val plain = sizes.map { sodium.randomBytes(it) }
            val e = encrypt(plain)
            assertEquals(SecretStream.HEADER_BYTES, e.header.size)
            e.chunks.zip(plain).forEach { (c, p) -> assertEquals(p.size + SecretStream.ABYTES, c.size) }
            assertContentEquals(plain.fold(ByteArray(0)) { acc, p -> acc + p }, decryptAll(e))
        }
    }

    @Test
    fun droppingLastChunkIsReportedAsTruncated() {
        val e = encrypt(List(3) { sodium.randomBytes(100) })
        assertFailsWith<CryptoException.TruncatedStream> { decryptAll(e, e.chunks.dropLast(1)) }
        assertFailsWith<CryptoException.TruncatedStream> { decryptAll(e, emptyList()) }
    }

    @Test
    fun reorderedChunksAreRejected() {
        val e = encrypt(List(3) { sodium.randomBytes(100) })
        assertFailsWith<CryptoException.AuthenticationFailed> {
            decryptAll(e, listOf(e.chunks[1], e.chunks[0], e.chunks[2]))
        }
    }

    @Test
    fun duplicatedChunkIsRejected() {
        val e = encrypt(List(3) { sodium.randomBytes(100) })
        assertFailsWith<CryptoException.AuthenticationFailed> {
            decryptAll(e, listOf(e.chunks[0], e.chunks[0], e.chunks[1], e.chunks[2]))
        }
    }

    @Test
    fun dataAfterFinalIsRejected() {
        val e = encrypt(List(2) { sodium.randomBytes(100) })
        SecretStreamDecryptor(e.key, e.header, sodium).use { dec ->
            e.chunks.forEach { dec.pull(it) }
            assertTrue(dec.isComplete)
            assertFailsWith<CryptoException.StreamFormat> { dec.pull(e.chunks[1]) }
        }
    }

    @Test
    fun truncatedOrFlippedChunkIsRejected() {
        val e = encrypt(listOf(sodium.randomBytes(100)))
        val c = e.chunks[0]
        val bad = listOf(
            c.copyOf(c.size - 1),
            c.copyOf(SecretStream.ABYTES - 1),
            c.withBitFlipped(0),
            c.withBitFlipped(c.size - 1),
        )
        for (b in bad) {
            assertFailsWith<CryptoException.AuthenticationFailed> { decryptAll(e, listOf(b)) }
        }
    }

    @Test
    fun wrongKeyOrHeaderIsRejected() {
        val e = encrypt(listOf(sodium.randomBytes(100)))
        val wrongKey = Encrypted(sodium.randomBytes(SecretStream.KEY_BYTES), e.header, e.chunks)
        val wrongHeader = Encrypted(e.key, e.header.withBitFlipped(3), e.chunks)
        assertFailsWith<CryptoException.AuthenticationFailed> { decryptAll(wrongKey) }
        assertFailsWith<CryptoException.AuthenticationFailed> { decryptAll(wrongHeader) }
        assertFailsWith<CryptoException.InvalidInput> {
            SecretStreamDecryptor(e.key, e.header.copyOf(10), sodium)
        }
    }

    @Test
    fun firstChunkAdIsAuthenticated() {
        val id = "attachment-${randomText(4)}".encodeToByteArray()
        val plain = List(2) { sodium.randomBytes(50) }
        val e = encrypt(plain, firstAd = id)
        assertContentEquals(plain[0] + plain[1], decryptAll(e, firstAd = id))
        assertFailsWith<CryptoException.AuthenticationFailed> { decryptAll(e, firstAd = null) }
        assertFailsWith<CryptoException.AuthenticationFailed> {
            decryptAll(e, firstAd = "attachment-other".encodeToByteArray())
        }
    }

    @Test
    fun oversizedChunksAreRejectedWithoutDecrypting() {
        val key = sodium.randomBytes(SecretStream.KEY_BYTES)
        SecretStreamEncryptor(key, sodium).use { enc ->
            assertFailsWith<CryptoException.InvalidInput> { enc.push(ByteArray(chunk + 1), isFinal = true) }
            val header = enc.header
            SecretStreamDecryptor(key, header, sodium).use { dec ->
                assertFailsWith<CryptoException.StreamFormat> { dec.pull(ByteArray(chunk + SecretStream.ABYTES + 1)) }
            }
        }
    }

    @Test
    fun pushAfterFinalIsRejected() {
        SecretStreamEncryptor(sodium.randomBytes(SecretStream.KEY_BYTES), sodium).use { enc ->
            enc.push(ByteArray(1), isFinal = true)
            assertFailsWith<CryptoException.StreamFormat> { enc.push(ByteArray(1), isFinal = true) }
        }
    }

    @Test
    fun tagsOtherThanMessageAndFinalAreRejected() {
        // Build a TAG_PUSH chunk with the raw primitive: the app's encryptor never produces this tag.
        val key = sodium.randomBytes(SecretStream.KEY_BYTES)
        val header = ByteArray(SecretStream.HEADER_BYTES)
        val raw = sodium.secretStreamInitPush(key, header).use { state ->
            sodium.secretStreamPush(state, ByteArray(10), null, SecretStream.TAG_PUSH)
        }
        SecretStreamDecryptor(key, header, sodium).use { dec ->
            assertFailsWith<CryptoException.StreamFormat> { dec.pull(raw) }
            assertFalse(dec.isComplete)
        }
    }
}
