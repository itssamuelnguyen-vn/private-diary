package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 6.1 `crypto_box_seal` / `crypto_box_seal_open` (X25519 sealed box, .pdpkg package key, SPEC 5.4). */
class SealedBoxTest {
    private val box = SealedBox(sodium)

    @Test
    fun roundTripForSeveralSizes() {
        box.generateKeyPair().use { recipient ->
            for (size in listOf(0, 1, 32, 1000)) {
                val message = sodium.randomBytes(size)
                val sealed = box.seal(recipient.publicKey, message)
                assertEquals(size + SealedBox.SEAL_BYTES, sealed.size)
                assertContentEquals(message, box.open(recipient, sealed))
            }
        }
    }

    @Test
    fun eachSealUsesAFreshEphemeralKey() {
        box.generateKeyPair().use { recipient ->
            val message = sodium.randomBytes(32)
            assertFalse(box.seal(recipient.publicKey, message).contentEquals(box.seal(recipient.publicKey, message)))
        }
    }

    @Test
    fun wrongSecretKeyIsRejected() {
        box.generateKeyPair().use { recipient ->
            box.generateKeyPair().use { other ->
                val sealed = box.seal(recipient.publicKey, sodium.randomBytes(32))
                assertFailsWith<CryptoException.AuthenticationFailed> { box.open(other, sealed) }
            }
        }
    }

    @Test
    fun flippedBitAnywhereIsRejected() {
        box.generateKeyPair().use { recipient ->
            val sealed = box.seal(recipient.publicKey, sodium.randomBytes(32))
            // Ephemeral public key, MAC, ciphertext.
            for (index in listOf(0, 31, 32, 47, 48, sealed.size - 1)) {
                assertFailsWith<CryptoException.AuthenticationFailed>("index $index") {
                    box.open(recipient, sealed.withBitFlipped(index, bit = index % 8))
                }
            }
        }
    }

    @Test
    fun truncatedOrExtendedCiphertextIsRejected() {
        box.generateKeyPair().use { recipient ->
            val sealed = box.seal(recipient.publicKey, sodium.randomBytes(32))
            val bad = listOf(
                sealed.copyOf(sealed.size - 1),
                sealed.copyOf(SealedBox.SEAL_BYTES),
                sealed.copyOf(SealedBox.SEAL_BYTES - 1),
                ByteArray(0),
                sealed + 0,
            )
            for (b in bad) {
                assertFailsWith<CryptoException.AuthenticationFailed>("size ${b.size}") { box.open(recipient, b) }
            }
        }
    }

    @Test
    fun invalidKeysAreRejected() {
        assertFailsWith<CryptoException.InvalidInput> { box.seal(ByteArray(31), ByteArray(1)) }
        // All-zero public key: a low-order point, crypto_box_seal refuses it.
        assertFailsWith<CryptoException.InvalidInput> { box.seal(ByteArray(SealedBox.PUBLIC_KEY_BYTES), ByteArray(1)) }
        assertFailsWith<CryptoException.InvalidInput> { BoxKeyPair(ByteArray(32), ByteArray(16)) }
    }

    @Test
    fun closeWipesTheSecretKey() {
        val pair = box.generateKeyPair()
        pair.close()
        assertTrue(pair.secretKey.all { it == 0.toByte() })
    }

    /**
     * Vector computed OUTSIDE this code with PyNaCl 1.6.2 `SealedBox`; the public key was checked against
     * `cryptography`'s X25519. PUBLIC FIXTURE: the secret key is the bytes 0xc0..0xdf, not a real key (SPEC 6.7).
     */
    @Test
    fun opensIndependentlySealedBox() {
        val recipient = BoxKeyPair(
            hexBytes("dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d44"),
            hexBytes("c0c1c2c3c4c5c6c7c8c9cacbcccdcecfd0d1d2d3d4d5d6d7d8d9dadbdcdddedf"),
        )
        val sealed = hexBytes(
            "05f79a6a3cb9121846604b991aee3698e1ade2d7d37f7d7c7ebe938fd7658671610248ff123ac8382e2dd4e83f18f6b7" +
                "0cef3eecbb161365ec5d8dc984a86080a2618bc9d5a52d78069103",
        )
        assertContentEquals("package key: PUBLIC FIXTURE".encodeToByteArray(), box.open(recipient, sealed))
    }
}

/** SPEC 6.1 `crypto_hash_sha256` (image integrity). Vectors from FIPS 180-2 ("", "abc") and Python hashlib. */
class Sha256Test {
    private val sha = Sha256(sodium)

    @Test
    fun matchesKnownAnswers() {
        assertContentEquals(
            hexBytes("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
            sha.hash(ByteArray(0)),
        )
        assertContentEquals(
            hexBytes("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
            sha.hash("abc".encodeToByteArray()),
        )
        // bytes 0..255 repeated 1000 times (256,000 bytes): more than one internal block, length > 2^16.
        assertContentEquals(
            hexBytes("b57b64b198d5d59ce5a22a9b9f25e72a7d081476d432051aa923f3dbebb90934"),
            sha.hash(ByteArray(256_000) { (it % 256).toByte() }),
        )
    }

    @Test
    fun oneBitChangesTheHash() {
        val input = sodium.randomBytes(1000)
        assertEquals(Sha256.BYTES, sha.hash(input).size)
        assertFalse(sha.hash(input).contentEquals(sha.hash(input.withBitFlipped(500))))
    }
}
