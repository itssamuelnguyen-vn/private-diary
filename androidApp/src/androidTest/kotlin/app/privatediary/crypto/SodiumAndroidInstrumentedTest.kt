package app.privatediary.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.BoxKeyPair
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.SecretStreamCipher
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared crypto core through the lazysodium-android binding, on a real phone (the JVM binding is covered by
 * shared/src/jvmTest). Runs only through adb (no emulator, not on CI).
 */
@RunWith(AndroidJUnit4::class)
class SodiumAndroidInstrumentedTest {
    private val sodium = Sodium.primitives

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun randomText() = sodium.randomBytes(16).joinToString("") { (it.toInt() and 0xFF).toString(16) }

    @Test
    fun knownAnswersMatchIndependentBlake2b() {
        // PUBLIC FIXTURE, same vectors as shared/src/jvmTest KnownAnswerTest (computed with Python hashlib).
        val master = ByteArray(32) { it.toByte() }
        val kdf = Kdf(sodium)
        assertContentEquals(
            hex("8d801eb3dc5137a83751782b30dc3e036daec352b2c67f4b27f3466e72ab0bb4"),
            kdf.derive(master, KdfContext.RECOVERY),
        )
        assertContentEquals(
            hex("f5139e486e0b6136602befb8e6248d2db89b2d9f2ebf05d29cc30fa71cf32dff"),
            kdf.derive(master, KdfContext.SQLCIPHER),
        )
        assertContentEquals(
            hex("cb2f5160fc1f7e05a55ef49d340b48da2e5a78099d53393351cd579dd42503d6"),
            sodium.blake2b(32, master),
        )
    }

    @Test
    fun aeadRoundTripAndTamperDetection() {
        val aead = Aead(sodium)
        val key = sodium.randomBytes(Aead.KEY_BYTES)
        val ad = "pd-test|android".encodeToByteArray()
        val plain = sodium.randomBytes(1000)
        val sealed = aead.seal(key, plain, ad)
        assertContentEquals(plain, aead.open(key, sealed, ad))
        val ct = sealed.ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFailsWith<CryptoException.AuthenticationFailed> {
            aead.open(key, Sealed(sealed.nonce, ct), ad)
        }
        assertFailsWith<CryptoException.AuthenticationFailed> {
            aead.open(sodium.randomBytes(Aead.KEY_BYTES), sealed, ad)
        }
    }

    @Test
    fun secretStreamRoundTripAndTruncation() {
        val key = sodium.randomBytes(SecretStream.KEY_BYTES)
        val cipher = SecretStreamCipher(sodium)
        val plain = sodium.randomBytes(2 * SecretStream.CHUNK_BYTES + 1000)
        val data = cipher.encrypt(key, plain)
        assertContentEquals(plain, cipher.decrypt(key, data))
        val withoutFinal = data.copyOf(SecretStream.HEADER_BYTES + 2 * (SecretStream.CHUNK_BYTES + SecretStream.ABYTES))
        assertFailsWith<CryptoException.TruncatedStream> { cipher.decrypt(key, withoutFinal) }
    }

    /**
     * Same independent vectors as shared/src/jvmTest `IndependentVectorsTest`, `SealedBoxTest`, `Sha256Test` and
     * `SecretStreamCipherTest` (argon2-cffi, PyNaCl, `cryptography`, hashlib; review finding 3): a binding mistake
     * that is symmetric on one platform shows up here. PUBLIC FIXTURE: no value below is a real secret.
     */
    @Test
    fun independentVectorsMatch() {
        val salt = hex("101112131415161718191a1b1c1d1e1f")
        val argon = Argon2id(sodium)
        val argonVectors = listOf(
            KdfParams.ANDROID_DEFAULT to "bdcff07edfe9a2ab53861da99e3f3c2e8e35dbf17cb9890a116c00d26c11e5ae",
            KdfParams.ANDROID_LOW to "1cbe4de574341d2c33284dca474888e52f6e1518c2e17cf8360d1f1166b261f4",
        )
        for ((params, expected) in argonVectors) {
            val key = Password.fromChars("nhật ký mẫu: không phải mật khẩu thật").use {
                argon.deriveKey(it, salt, params)
            }
            assertContentEquals(hex(expected), key, params.toString())
        }

        val aeadKey = hex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val aeadNonce = hex("404142434445464748494a4b4c4d4e4f5051525354555657")
        val aeadAd = hex("50515253c0c1c2c3c4c5c6c7")
        val aeadPlain = (
            "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, " +
                "sunscreen would be it."
            ).encodeToByteArray()
        val aeadExpected = hex(
            "bd6d179d3e83d43b9576579493c0e939572a1700252bfaccbed2902c21396cbb731c7f1b0b4aa6440bf3a82f4eda7e39" +
                "ae64c6708c54c216cb96b72e1213b4522f8c9ba40db5d945b11b69b982c1bb9e3f3fac2bc369488f76b2383565d3fff9" +
                "21f9664c97637da9768812f615c68b13b52e" + "c0875924c1c7987947deafd8780acf49",
        )
        assertContentEquals(aeadExpected, sodium.aeadEncrypt(aeadPlain, aeadAd, aeadNonce, aeadKey))
        assertContentEquals(aeadPlain, Aead(sodium).open(aeadKey, Sealed(aeadNonce, aeadExpected), aeadAd))

        assertContentEquals(
            "single final chunk, PUBLIC FIXTURE".encodeToByteArray(),
            SecretStreamCipher(sodium).decrypt(
                hex("e0e1e2e3e4e5e6e7e8e9eaebecedeeeff0f1f2f3f4f5f6f7f8f9fafbfcfdfeff"),
                hex(
                    "303132333435363738393a3b3c3d3e3f40414243444546478c4d47224008f2a7de6d7396e9c4b7d623211ef09a4b3fce" +
                        "a896832ff29b2d071632c7b4e8d47b29d02374c8ab246aab96ca8f",
                ),
                "attachment-0002".encodeToByteArray(),
            ),
        )

        val recipient = BoxKeyPair(
            hex("dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d44"),
            hex("c0c1c2c3c4c5c6c7c8c9cacbcccdcecfd0d1d2d3d4d5d6d7d8d9dadbdcdddedf"),
        )
        val boxed = hex(
            "05f79a6a3cb9121846604b991aee3698e1ade2d7d37f7d7c7ebe938fd7658671610248ff123ac8382e2dd4e83f18f6b7" +
                "0cef3eecbb161365ec5d8dc984a86080a2618bc9d5a52d78069103",
        )
        assertContentEquals("package key: PUBLIC FIXTURE".encodeToByteArray(), SealedBox(sodium).open(recipient, boxed))

        assertContentEquals(
            hex("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
            Sha256(sodium).hash("abc".encodeToByteArray()),
        )
    }

    @Test
    fun sealedBoxRoundTripAndWrongKey() {
        val box = SealedBox(sodium)
        box.generateKeyPair().use { recipient ->
            box.generateKeyPair().use { other ->
                val message = sodium.randomBytes(32)
                val sealed = box.seal(recipient.publicKey, message)
                assertContentEquals(message, box.open(recipient, sealed))
                assertFailsWith<CryptoException.AuthenticationFailed> { box.open(other, sealed) }
            }
        }
    }

    @Test
    fun keyfileWithAndroidDefaultParamsOnDisk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.noBackupFilesDir, "pd-test-keyfile")
        dir.deleteRecursively()
        dir.mkdirs()
        try {
            val password = randomText()
            val service = KeyfileService(sodium)
            val created = Password.fromChars(password).use { service.create(it, KdfParams.ANDROID_DEFAULT) }
            val store = KeyfileStore(dir)
            store.write(created.keyfile)
            val loaded = store.read()
            assertEquals(KeyfileSource.MAIN, loaded.source)
            val dek = Password.fromChars(password).use { service.unlockWithPassword(loaded.keyfile, it) }
            assertContentEquals(created.dek, dek)
            RecoveryKey.parse(created.recoveryKey.toDisplayString(), sodium).use {
                assertContentEquals(created.dek, service.unlockWithRecoveryKey(loaded.keyfile, it))
            }
            assertFailsWith<CryptoException.WrongPassword> {
                Password.fromChars(randomText()).use { service.unlockWithPassword(loaded.keyfile, it) }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun calibrationPicksASpecPreset() {
        val chosen = Argon2id(sodium).calibrate()
        assertTrue(chosen == KdfParams.ANDROID_DEFAULT || chosen == KdfParams.ANDROID_LOW)
    }
}
