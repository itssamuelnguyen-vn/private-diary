package app.privatediary.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.BioSlot
import app.privatediary.shared.crypto.keyfile.KeyfileCodec
import app.privatediary.shared.crypto.keyfile.KeyfileService
import java.security.InvalidAlgorithmParameterException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.IllegalBlockSizeException
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * KEK_bio on a real device (SPEC 6.2, 6.3). Runs only through adb on a phone (no emulator, not on CI).
 *
 * The auth-free key spec below exists ONLY in androidTest, so wrapping can be tested without BiometricPrompt.
 * Every test uses its own random alias and deletes it afterwards.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreKeysInstrumentedTest {
    private val sodium = Sodium.primitives
    private val alias = "pd_bio_test_" + sodium.randomBytes(6).joinToString("") { (it.toInt() and 0xFF).toString(16) }
    private val keys = KeystoreKeys(alias, ::authFreeTestSpec)

    @After
    fun deleteAlias() {
        keys.deleteKey()
        assertFalse(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(alias))
    }

    private fun dek() = sodium.randomBytes(32)

    @Test
    fun wrapAndUnwrapRoundTrip() {
        keys.createKey()
        val dek = dek()
        val slot = keys.wrapDek(keys.encryptCipher(), dek)
        assertEquals(alias, slot.alias)
        assertEquals(12, slot.iv.size)
        assertEquals(48, slot.ciphertext.size)
        assertContentEquals(dek, keys.unwrapDek(keys.decryptCipher(slot), slot))
    }

    @Test
    fun keystoreGeneratesFreshIvForEveryWrap() {
        keys.createKey()
        val dek = dek()
        val a = keys.wrapDek(keys.encryptCipher(), dek)
        val b = keys.wrapDek(keys.encryptCipher(), dek)
        assertFalse(a.iv.contentEquals(b.iv))
        assertFalse(a.ciphertext.contentEquals(b.ciphertext))
    }

    @Test
    fun tamperedSlotIsRejected() {
        keys.createKey()
        val slot = keys.wrapDek(keys.encryptCipher(), dek())
        for (index in listOf(0, 31, 47)) {
            val ct = slot.ciphertext.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            val tampered = BioSlot(slot.alias, slot.iv, ct)
            assertFailsWith<BiometricKeyException.AuthenticationFailed> {
                keys.unwrapDek(keys.decryptCipher(tampered), tampered)
            }
        }
        val iv = slot.iv.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val otherIv = BioSlot(slot.alias, iv, slot.ciphertext)
        assertFailsWith<BiometricKeyException.AuthenticationFailed> {
            keys.unwrapDek(keys.decryptCipher(otherIv), otherIv)
        }
    }

    @Test
    fun recreatedKeyCannotOpenOldSlot() {
        keys.createKey()
        val slot = keys.wrapDek(keys.encryptCipher(), dek())
        keys.createKey()
        assertFailsWith<BiometricKeyException.AuthenticationFailed> {
            keys.unwrapDek(keys.decryptCipher(slot), slot)
        }
        keys.deleteKey()
        assertFalse(keys.hasKey())
        assertFailsWith<BiometricKeyException.KeyMissing> { keys.decryptCipher(slot) }
    }

    @Test
    fun bioSlotSurvivesKeyfileRoundTrip() {
        keys.createKey()
        val service = KeyfileService(sodium)
        val created = Password.fromChars(sodium.randomBytes(12).joinToString(",")).use {
            service.create(it, KdfParams.ANDROID_DEFAULT)
        }
        val withBio = service.setBio(created.keyfile, keys.wrapDek(keys.encryptCipher(), created.dek))
        val slot = checkNotNull(KeyfileCodec.decode(KeyfileCodec.encode(withBio)).bio)
        assertContentEquals(created.dek, keys.unwrapDek(keys.decryptCipher(slot), slot))
    }

    @Test
    fun productionSpecMatchesSpec63AndRefusesUseWithoutBiometric() {
        val prod = KeystoreKeys(alias, KeystoreKeys::productionSpec)
        try {
            prod.createKey()
        } catch (e: InvalidAlgorithmParameterException) {
            // Needs a secure lock screen and an enrolled strong biometric on the test phone.
            assumeTrue("no secure lock screen or no enrolled fingerprint: $e", false)
        }
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as SecretKey
        val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        assertEquals(256, info.keySize)
        assertTrue(info.isUserAuthenticationRequired)
        assertTrue(info.isInvalidatedByBiometricEnrollment)
        assertEquals(0, info.userAuthenticationValidityDurationSeconds)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(KeyProperties.AUTH_BIOMETRIC_STRONG, info.userAuthenticationType)
        }
        assertFailsWith<BiometricKeyException.NotAuthenticated> { prod.wrapDek(prod.encryptCipher(), dek()) }
    }

    @Test
    fun strongBoxFailureReportedAsProviderExceptionFallsBackToARegularKey() {
        // Review finding 5b: some devices throw ProviderException (not StrongBoxUnavailableException).
        val fallback = KeystoreKeys(alias, ::authFreeTestSpec) { spec ->
            if (spec.isStrongBoxBacked) throw ProviderException("simulated StrongBox failure")
            KeystoreKeys.generateInKeystore(spec)
        }
        assertFalse(fallback.createKey())
        assertTrue(fallback.hasKey())
        val dek = dek()
        val slot = fallback.wrapDek(fallback.encryptCipher(), dek)
        assertContentEquals(dek, fallback.unwrapDek(fallback.decryptCipher(slot), slot))
    }

    @Test
    fun doFinalErrorsAreClassifiedByTheirCause() {
        // Review finding 6, with the real Android exception types.
        fun failure(cause: Throwable) = IllegalBlockSizeException("doFinal").apply { initCause(cause) }
        val invalidated = classifyDoFinalError(failure(KeyPermanentlyInvalidatedException()))
        assertIs<BiometricKeyException.KeyInvalidated>(invalidated)
        assertIs<BiometricKeyException.NotAuthenticated>(classifyDoFinalError(failure(UserNotAuthenticatedException())))
        assertIs<BiometricKeyException.Failed>(classifyDoFinalError(failure(RuntimeException("hardware"))))
    }

    private companion object {
        /** TEST ONLY: same key as production but usable without authentication. Never in main sources. */
        fun authFreeTestSpec(alias: String, strongBox: Boolean): KeyGenParameterSpec =
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setIsStrongBoxBacked(strongBox)
                .build()
    }
}
