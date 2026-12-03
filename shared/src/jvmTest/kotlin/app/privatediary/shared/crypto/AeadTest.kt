package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** SPEC 10.1 groups "AEAD / key wrapping" and "AEAD". */
class AeadTest {
    private val aead = Aead(sodium)
    private val ad = "pd-test|aead".encodeToByteArray()

    private fun key() = sodium.randomBytes(Aead.KEY_BYTES)

    @Test
    fun roundTripForSeveralSizes() {
        val key = key()
        for (size in listOf(0, 1, 32, 1000, 70_000)) {
            val plaintext = sodium.randomBytes(size)
            val sealed = aead.seal(key, plaintext, ad)
            assertEquals(Aead.NONCE_BYTES, sealed.nonce.size)
            assertEquals(size + Aead.TAG_BYTES, sealed.ciphertext.size)
            assertContentEquals(plaintext, aead.open(key, sealed, ad))
        }
    }

    @Test
    fun wrongKeyIsRejected() {
        val sealed = aead.seal(key(), sodium.randomBytes(48), ad)
        assertFailsWith<CryptoException.AuthenticationFailed> { aead.open(key(), sealed, ad) }
    }

    @Test
    fun flippedBitAnywhereInCiphertextOrTagIsRejected() {
        val key = key()
        val sealed = aead.seal(key, sodium.randomBytes(48), ad)
        val ct = sealed.ciphertext
        for (index in listOf(0, ct.size / 2, ct.size - Aead.TAG_BYTES, ct.size - 1)) {
            val tampered = Sealed(sealed.nonce, ct.withBitFlipped(index, bit = index % 8))
            assertFailsWith<CryptoException.AuthenticationFailed> { aead.open(key, tampered, ad) }
        }
    }

    @Test
    fun flippedBitInNonceIsRejected() {
        val key = key()
        val sealed = aead.seal(key, sodium.randomBytes(48), ad)
        val tampered = Sealed(sealed.nonce.withBitFlipped(Aead.NONCE_BYTES - 1), sealed.ciphertext)
        assertFailsWith<CryptoException.AuthenticationFailed> { aead.open(key, tampered, ad) }
    }

    @Test
    fun differentAdIsRejected() {
        val key = key()
        val sealed = aead.seal(key, sodium.randomBytes(48), ad)
        assertFailsWith<CryptoException.AuthenticationFailed> {
            aead.open(key, sealed, "pd-test|other".encodeToByteArray())
        }
        assertFailsWith<CryptoException.AuthenticationFailed> { aead.open(key, sealed, ByteArray(0)) }
    }

    @Test
    fun truncatedOrExtendedCiphertextIsRejected() {
        val key = key()
        val sealed = aead.seal(key, sodium.randomBytes(48), ad)
        val ct = sealed.ciphertext
        for (bad in listOf(ct.copyOf(ct.size - 1), ct.copyOf(Aead.TAG_BYTES), ct.copyOf(3), ByteArray(0), ct + 0)) {
            assertFailsWith<CryptoException.AuthenticationFailed> { aead.open(key, Sealed(sealed.nonce, bad), ad) }
        }
    }

    @Test
    fun thousandEncryptionsOfSameDataUseThousandDistinctNonces() {
        val key = key()
        val plaintext = sodium.randomBytes(32)
        val nonces = HashSet<String>()
        val ciphertexts = HashSet<String>()
        repeat(1000) {
            val sealed = aead.seal(key, plaintext, ad)
            nonces += sealed.nonce.joinToString(",")
            ciphertexts += sealed.ciphertext.joinToString(",")
        }
        assertEquals(1000, nonces.size)
        assertEquals(1000, ciphertexts.size)
    }

    @Test
    fun wrongSizedKeyOrNonceIsInvalidInput() {
        assertFailsWith<CryptoException.InvalidInput> { aead.seal(ByteArray(16), ByteArray(1), ad) }
        val key = key()
        val sealed = aead.seal(key, ByteArray(1), ad)
        assertFailsWith<CryptoException.InvalidInput> {
            aead.open(key, Sealed(sealed.nonce.copyOf(12), sealed.ciphertext), ad)
        }
    }
}
