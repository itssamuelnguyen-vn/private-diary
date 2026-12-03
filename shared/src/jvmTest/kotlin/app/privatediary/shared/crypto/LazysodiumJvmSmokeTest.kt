package app.privatediary.shared.crypto

import com.goterl.lazysodium.LazySodiumJava
import com.goterl.lazysodium.SodiumJava
import com.goterl.lazysodium.interfaces.AEAD
import com.goterl.lazysodium.interfaces.PwHash
import com.sun.jna.NativeLong
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Phase 0 (SPEC 11.1): proves libsodium loads and runs on the JVM through lazysodium-java.
 * Calls the library directly; the crypto core and the full section 10.1 test suite came in Phase 1.
 * Every key, nonce, salt and password is random on every run (CLAUDE.md, SPEC 6.7).
 */
class LazysodiumJvmSmokeTest {

    private val sodium = SodiumJava()
    private val ls = LazySodiumJava(sodium)
    private val aead: AEAD.Native = ls
    private val ad = "pd-phase0-smoke".encodeToByteArray()

    @Test
    fun sodiumInitSucceeds() {
        // 0 = just initialized, 1 = already initialized; -1 = error.
        assertTrue(sodium.sodium_init() >= 0)
    }

    @Test
    fun randomBytesAreFreshEachCall() {
        val a = ls.randomBytesBuf(KEY_BYTES)
        val b = ls.randomBytesBuf(KEY_BYTES)
        assertEquals(KEY_BYTES, a.size)
        assertNotEquals(a.toList(), b.toList(), "two randombytes_buf calls must differ")
    }

    @Test
    fun xchachaAeadRoundTrip() {
        val key = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val msg = ls.randomBytesBuf(MSG_BYTES)
        val (nonce, ct) = encrypt(key, msg)

        val out = ByteArray(msg.size)
        assertTrue(decrypt(out, ct, nonce, key, ad))
        assertContentEquals(msg, out)
    }

    @Test
    fun xchachaAeadRejectsWrongKey() {
        val key = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val otherKey = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val (nonce, ct) = encrypt(key, ls.randomBytesBuf(MSG_BYTES))
        assertFalse(decrypt(ByteArray(MSG_BYTES), ct, nonce, otherKey, ad))
    }

    @Test
    fun xchachaAeadRejectsTamperedCiphertextAndAd() {
        val key = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val (nonce, ct) = encrypt(key, ls.randomBytesBuf(MSG_BYTES))

        val flipped = ct.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }
        assertFalse(decrypt(ByteArray(MSG_BYTES), flipped, nonce, key, ad))

        val otherAd = "pd-phase0-other".encodeToByteArray()
        assertFalse(decrypt(ByteArray(MSG_BYTES), ct, nonce, key, otherAd))
    }

    @Test
    fun xchachaAeadRejectsTruncatedCiphertext() {
        val key = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val (nonce, ct) = encrypt(key, ls.randomBytesBuf(MSG_BYTES))
        val truncated = ct.copyOf(ct.size - 1)
        assertFalse(decrypt(ByteArray(MSG_BYTES), truncated, nonce, key, ad))
    }

    @Test
    fun argon2idDerivesDeterministicKeyPerSalt() {
        val password = ls.randomBytesBuf(PASSWORD_BYTES)
        val salt1 = ls.randomBytesBuf(PwHash.SALTBYTES)
        val salt2 = ls.randomBytesBuf(PwHash.SALTBYTES)

        val k1 = argon2id(password, salt1)
        val k1Again = argon2id(password, salt1)
        val k2 = argon2id(password, salt2)

        assertContentEquals(k1, k1Again)
        assertNotEquals(k1.toList(), k2.toList(), "a different salt must give a different key")
    }

    private fun encrypt(key: ByteArray, msg: ByteArray): Pair<ByteArray, ByteArray> {
        val nonce = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_NPUBBYTES)
        val ct = ByteArray(msg.size + AEAD.XCHACHA20POLY1305_IETF_ABYTES)
        val ctLen = LongArray(1)
        assertTrue(
            aead.cryptoAeadXChaCha20Poly1305IetfEncrypt(
                ct, ctLen, msg, msg.size.toLong(), ad, ad.size.toLong(), null, nonce, key,
            ),
        )
        assertEquals(ct.size.toLong(), ctLen[0])
        return nonce to ct
    }

    private fun decrypt(out: ByteArray, ct: ByteArray, nonce: ByteArray, key: ByteArray, ad: ByteArray): Boolean =
        aead.cryptoAeadXChaCha20Poly1305IetfDecrypt(
            out, LongArray(1), null, ct, ct.size.toLong(), ad, ad.size.toLong(), nonce, key,
        )

    private fun argon2id(password: ByteArray, salt: ByteArray): ByteArray {
        val out = ByteArray(KEY_BYTES)
        // Smallest parameters SPEC 6.1 accepts from a file (32 MiB, ops 2), to keep the test fast.
        assertTrue(
            ls.cryptoPwHash(
                out, out.size, password, password.size, salt,
                ARGON_OPS, NativeLong(ARGON_MEM), PwHash.Alg.PWHASH_ALG_ARGON2ID13,
            ),
        )
        return out
    }

    private companion object {
        const val KEY_BYTES = 32
        const val MSG_BYTES = 1000
        const val PASSWORD_BYTES = 24
        const val ARGON_OPS = 2L
        const val ARGON_MEM = 32L * 1024 * 1024
    }
}
