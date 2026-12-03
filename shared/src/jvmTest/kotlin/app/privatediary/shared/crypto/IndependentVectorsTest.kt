package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals

/**
 * Known-answer vectors computed OUTSIDE this code, each by two independent implementations that agreed:
 * - Argon2id: argon2-cffi 25.1 (the reference phc-winner-argon2 code) and PyNaCl 1.6.2 `argon2id.kdf`.
 * - XChaCha20-Poly1305: draft-irtf-cfrg-xchacha-03 appendix A.3.1, recomputed with a Python HChaCha20 on top of
 *   `cryptography`'s ChaCha20Poly1305 and with PyNaCl.
 * - secretstream: a Python implementation of the construction (HChaCha20, ChaCha20, Poly1305 from `cryptography`),
 *   whose output PyNaCl's `crypto_secretstream_xchacha20poly1305_pull` decrypts to the same chunks and tags.
 *
 * Round-trip tests cannot catch a symmetric binding mistake (wrong algorithm constant, swapped ops/mem, a lazysodium
 * upgrade changing an enum, `NativeLong` sizes differing between platforms); these vectors do (review finding 3).
 *
 * PUBLIC FIXTURE: every key, salt, nonce, header and password below is a published test value, not a secret
 * (SPEC 6.7). androidApp/src/androidTest `SodiumAndroidInstrumentedTest` has the same vectors for the Android binding.
 */
class IndependentVectorsTest {

    @Test
    fun argon2idMatchesReferenceImplementation() {
        Password.fromChars(FIXTURE_PASSWORD).use { assertContentEquals(hexBytes(FIXTURE_PASSWORD_NFC_UTF8), it.bytes) }
        val argon = Argon2id(sodium)
        val salt = hexBytes("101112131415161718191a1b1c1d1e1f")
        val vectors = listOf(
            TEST_KDF to "ba44abe4c06b97089fd51bcacd04ef877ec4cf12da9842e1c0c7ed78fbbab843",
            KdfParams.ANDROID_DEFAULT to "bdcff07edfe9a2ab53861da99e3f3c2e8e35dbf17cb9890a116c00d26c11e5ae",
            KdfParams.ANDROID_LOW to "1cbe4de574341d2c33284dca474888e52f6e1518c2e17cf8360d1f1166b261f4",
        )
        for ((params, expected) in vectors) {
            val key = Password.fromChars(FIXTURE_PASSWORD).use { argon.deriveKey(it, salt, params) }
            assertContentEquals(hexBytes(expected), key, params.toString())
        }
    }

    @Test
    fun xchacha20Poly1305MatchesIetfDraftVector() {
        val key = hexBytes("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = hexBytes("404142434445464748494a4b4c4d4e4f5051525354555657")
        val ad = hexBytes("50515253c0c1c2c3c4c5c6c7")
        val plaintext = (
            "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, " +
                "sunscreen would be it."
            ).encodeToByteArray()
        val expected = hexBytes(
            "bd6d179d3e83d43b9576579493c0e939572a1700252bfaccbed2902c21396cbb731c7f1b0b4aa6440bf3a82f4eda7e39" +
                "ae64c6708c54c216cb96b72e1213b4522f8c9ba40db5d945b11b69b982c1bb9e3f3fac2bc369488f76b2383565d3fff9" +
                "21f9664c97637da9768812f615c68b13b52e" + "c0875924c1c7987947deafd8780acf49",
        )
        assertContentEquals(expected, sodium.aeadEncrypt(plaintext, ad, nonce, key))
        assertContentEquals(plaintext, Aead(sodium).open(key, Sealed(nonce, expected), ad))
    }

    @Test
    fun secretStreamDecryptsIndependentCiphertext() {
        val key = hexBytes("a0a1a2a3a4a5a6a7a8a9aaabacadaeafb0b1b2b3b4b5b6b7b8b9babbbcbdbebf")
        val header = hexBytes("606162636465666768696a6b6c6d6e6f7071727374757677")
        val chunks = listOf(
            "be3dca8a7f527802fdb654d46e1ede99c0889076778783142f6fef92b4ee7d7dbc74d3ab209ef3aed175570451b8e1b9" +
                "19011b2e295f216056",
            "064e4b05a15a2b025a89104e3ed4d7286e12364c826190",
            "6437ddcf5ebd1b00e446410cc890f90dc5dbf61811",
        ).map(::hexBytes)
        SecretStreamDecryptor(key, header, sodium).use { dec ->
            assertContentEquals(
                "first chunk of the PUBLIC FIXTURE stream".encodeToByteArray(),
                dec.pull(chunks[0], "attachment-0001".encodeToByteArray()),
            )
            assertContentEquals("second".encodeToByteArray(), dec.pull(chunks[1]))
            assertContentEquals("last".encodeToByteArray(), dec.pull(chunks[2]))
            dec.finish()
        }
    }

    private companion object {
        /** PUBLIC FIXTURE, not a real password: Vietnamese text so the vector also covers NFC + UTF-8. */
        const val FIXTURE_PASSWORD = "nhật ký mẫu: không phải mật khẩu thật"
        const val FIXTURE_PASSWORD_NFC_UTF8 =
            "6e68e1baad74206bc3bd206de1baab753a206b68c3b46e67207068e1baa369206de1baad74206b68e1baa975207468e1baad74"
    }
}
