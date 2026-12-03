package app.privatediary.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.SecretStreamDecryptor
import app.privatediary.shared.crypto.SecretStreamEncryptor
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
        val key = sodium.randomBytes(32)
        val chunks = listOf(64 * 1024, 64 * 1024, 1000).map { sodium.randomBytes(it) }
        val (header, encrypted) = SecretStreamEncryptor(key, sodium).use { enc ->
            enc.header to chunks.mapIndexed { i, c -> enc.push(c, isFinal = i == chunks.lastIndex) }
        }
        SecretStreamDecryptor(key, header, sodium).use { dec ->
            encrypted.zip(chunks).forEach { (e, c) -> assertContentEquals(c, dec.pull(e)) }
            dec.finish()
        }
        SecretStreamDecryptor(key, header, sodium).use { dec ->
            encrypted.dropLast(1).forEach { dec.pull(it) }
            assertFailsWith<CryptoException.TruncatedStream> { dec.finish() }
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
