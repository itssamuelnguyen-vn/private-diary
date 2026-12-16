package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CountingSodium
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KeyWrapAd
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.TEST_KDF
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.randomText
import app.privatediary.shared.crypto.sodium
import app.privatediary.shared.crypto.withBitFlipped
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/** SPEC 6.2 (key tree, AD), 6.3 (unlock flows, password change, new recovery key), 10.1 "AEAD / key wrapping". */
class KeyfileServiceTest {
    private val service = KeyfileService(sodium)

    private class Setup(val password: String, val created: KeyfileService.Created)

    private fun setup(): Setup {
        val password = randomText()
        return Setup(password, Password.fromChars(password).use { service.create(it, TEST_KDF) })
    }

    private fun unlockPass(kf: Keyfile, password: String): ByteArray =
        Password.fromChars(password).use { service.unlockWithPassword(kf, it) }

    private fun changePassword(kf: Keyfile, old: String, new: String): Keyfile =
        Password.fromChars(old).use { o -> Password.fromChars(new).use { n -> service.changePassword(kf, o, n) } }
            .keyfileOnly()

    /** The new keyfile; the KEK copies handed out with it (SPEC 7.3) are not needed here and are wiped. */
    private fun KeyfileService.Rewrapped.keyfileOnly(): Keyfile = use { it.keyfile }

    private fun Keyfile.withPass(slot: PassSlot) = Keyfile(kdf, slot, recovery, bio)

    private fun Keyfile.withRecovery(sealed: Sealed) = Keyfile(kdf, pass, RecoverySlot(sealed), bio)

    @Test
    fun createdKeyfileUnlocksToSameDekWithPasswordAndRecoveryKey() {
        val s = setup()
        assertEquals(32, s.created.dek.size)
        assertContentEquals(s.created.dek, unlockPass(s.created.keyfile, s.password))
        assertContentEquals(s.created.dek, service.unlockWithRecoveryKey(s.created.keyfile, s.created.recoveryKey))
        assertEquals(TEST_KDF, s.created.keyfile.kdf)
    }

    @Test
    fun recoveryKeySurvivesDisplayAndParse() {
        val s = setup()
        RecoveryKey.parse(s.created.recoveryKey.toDisplayString(), sodium).use { parsed ->
            assertContentEquals(s.created.dek, service.unlockWithRecoveryKey(s.created.keyfile, parsed))
        }
    }

    @Test
    fun eachCreateUsesFreshRandomness() {
        val a = setup().created
        val b = setup().created
        assertFalse(a.dek.contentEquals(b.dek))
        assertFalse(a.keyfile.pass.salt.contentEquals(b.keyfile.pass.salt))
        assertFalse(a.keyfile.pass.wrapped.nonce.contentEquals(b.keyfile.pass.wrapped.nonce))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val s = setup()
        assertFailsWith<CryptoException.WrongPassword> { unlockPass(s.created.keyfile, randomText()) }
        assertFailsWith<CryptoException.WrongPassword> { unlockPass(s.created.keyfile, s.password + " ") }
    }

    @Test
    fun wrongRecoveryKeyIsRejected() {
        val s = setup()
        RecoveryKey.generate(sodium).use { other ->
            assertFailsWith<CryptoException.WrongRecoveryKey> {
                service.unlockWithRecoveryKey(s.created.keyfile, other)
            }
        }
    }

    @Test
    fun tamperedPassSlotIsRejected() {
        val s = setup()
        val kf = s.created.keyfile
        val p = kf.pass
        val w = p.wrapped
        val tampered = listOf(
            PassSlot(p.salt.withBitFlipped(0), w),
            PassSlot(p.salt, Sealed(w.nonce.withBitFlipped(5), w.ciphertext)),
            PassSlot(p.salt, Sealed(w.nonce, w.ciphertext.withBitFlipped(0))),
            PassSlot(p.salt, Sealed(w.nonce, w.ciphertext.withBitFlipped(47))),
        )
        for (slot in tampered) {
            assertFailsWith<CryptoException.WrongPassword> { unlockPass(kf.withPass(slot), s.password) }
        }
    }

    @Test
    fun tamperedRecoverySlotIsRejected() {
        val s = setup()
        val kf = s.created.keyfile
        val r = kf.recovery.wrapped
        val tampered = listOf(
            Sealed(r.nonce.withBitFlipped(0), r.ciphertext),
            Sealed(r.nonce, r.ciphertext.withBitFlipped(20)),
        )
        for (sealed in tampered) {
            assertFailsWith<CryptoException.WrongRecoveryKey> {
                service.unlockWithRecoveryKey(kf.withRecovery(sealed), s.created.recoveryKey)
            }
        }
    }

    @Test
    fun adBindsEachWrapToItsSlot() {
        // Wrap the DEK with the right KEK_pass but the recovery slot's AD: it must be rejected, proving AD is checked.
        val s = setup()
        val kf = s.created.keyfile
        val kek = Password.fromChars(s.password).use { Argon2id(sodium).deriveKey(it, kf.pass.salt, kf.kdf) }
        val wrongAd = Aead(sodium).seal(kek, s.created.dek, KeyWrapAd.RECOVERY.encodeToByteArray())
        val swapped = kf.withPass(PassSlot(kf.pass.salt, wrongAd))
        assertFailsWith<CryptoException.WrongPassword> { unlockPass(swapped, s.password) }
    }

    @Test
    fun outOfRangeParamsInFileNeverReachTheKdf() {
        val counting = CountingSodium()
        val s = setup()
        val json = KeyfileCodec.encode(s.created.keyfile).decodeToString()
            .replace("\"ops\":${TEST_KDF.opsLimit}", "\"ops\":1")
        assertFailsWith<CryptoException.KdfParamsOutOfRange> {
            Password.fromChars(s.password).use {
                KeyfileService(counting).unlockWithPassword(KeyfileCodec.decode(json.encodeToByteArray()), it)
            }
        }
        assertEquals(0, counting.argon2Calls)
    }

    @Test
    fun changePasswordRewrapsSameDekWithNewSalt() {
        val s = setup()
        val newPassword = randomText()
        val changed = changePassword(s.created.keyfile, s.password, newPassword)
        assertFalse(changed.pass.salt.contentEquals(s.created.keyfile.pass.salt))
        assertContentEquals(s.created.dek, unlockPass(changed, newPassword))
        assertFailsWith<CryptoException.WrongPassword> { unlockPass(changed, s.password) }
        assertContentEquals(s.created.dek, service.unlockWithRecoveryKey(changed, s.created.recoveryKey))
        assertEquals(s.created.keyfile.kdf, changed.kdf)
    }

    @Test
    fun changePasswordRequiresCorrectOldPassword() {
        val s = setup()
        assertFailsWith<CryptoException.WrongPassword> {
            changePassword(s.created.keyfile, randomText(), randomText())
        }
        assertContentEquals(s.created.dek, unlockPass(s.created.keyfile, s.password))
    }

    @Test
    fun resetPasswordAfterRecoveryUnlock() {
        val s = setup()
        val newPassword = randomText()
        val reset = Password.fromChars(newPassword).use {
            service.resetPassword(s.created.keyfile, s.created.recoveryKey, it)
        }.keyfileOnly()
        assertContentEquals(s.created.dek, unlockPass(reset, newPassword))
        assertFailsWith<CryptoException.WrongPassword> { unlockPass(reset, s.password) }
    }

    @Test
    fun rotatingRecoveryKeyInvalidatesOldKeyOnly() {
        val s = setup()
        val rotated = Password.fromChars(s.password).use { service.rotateRecoveryKey(s.created.keyfile, it) }
        rotated.recoveryKey.use { newKey ->
            assertContentEquals(s.created.dek, service.unlockWithRecoveryKey(rotated.keyfile, newKey))
        }
        assertFailsWith<CryptoException.WrongRecoveryKey> {
            service.unlockWithRecoveryKey(rotated.keyfile, s.created.recoveryKey)
        }
        assertContentEquals(s.created.dek, unlockPass(rotated.keyfile, s.password))
        assertContentEquals(s.created.keyfile.pass.salt, rotated.keyfile.pass.salt)
    }

    @Test
    fun `a rotated recovery key comes with its KEK, and closing wipes both`() {
        val s = setup()
        val rotated = Password.fromChars(s.password).use { service.rotateRecoveryKey(s.created.keyfile, it) }
        assertTrue(KeyfileKeks(sodium).recoveryKekMatches(rotated.keyfile, rotated.recoveryKek))
        rotated.close()
        assertTrue(rotated.recoveryKek.all { it == 0.toByte() })
        assertTrue(rotated.recoveryKey.bytes.all { it == 0.toByte() })
    }

    @Test
    fun setBioAddsAndRemovesSlotWithoutTouchingOthers() {
        val s = setup()
        val bio = BioSlot("pd_bio_v1", sodium.randomBytes(12), sodium.randomBytes(48))
        val withBio = service.setBio(s.created.keyfile, bio)
        assertEquals("pd_bio_v1", withBio.bio?.alias)
        assertContentEquals(s.created.dek, unlockPass(withBio, s.password))
        assertEquals(null, service.setBio(withBio, null).bio)
    }

    // Review finding 1: the session DEK is wiped by the lock flow (SPEC 6.6) while a "new recovery key" or
    // "new password" action is still running. The new slot must still wrap THIS keyfile's DEK, never 32 zero bytes.
    // (The first version of these tests called the old API with a wiped / foreign DEK and failed: it was accepted.)
    @Test
    fun rotateRecoveryKeyWrapsTheKeyfilesDekEvenIfTheSessionDekWasWiped() {
        val s = setup()
        val expected = s.created.dek.copyOf()
        s.created.dek.fill(0)
        val rotated = Password.fromChars(s.password).use { service.rotateRecoveryKey(s.created.keyfile, it) }
        rotated.recoveryKey.use { assertContentEquals(expected, service.unlockWithRecoveryKey(rotated.keyfile, it)) }
    }

    @Test
    fun rotateRecoveryKeyNeedsTheRightPassword() {
        val s = setup()
        assertFailsWith<CryptoException.WrongPassword> {
            Password.fromChars(randomText()).use { service.rotateRecoveryKey(s.created.keyfile, it) }
        }
    }

    @Test
    fun resetPasswordWrapsTheKeyfilesDekEvenIfTheSessionDekWasWiped() {
        val s = setup()
        val expected = s.created.dek.copyOf()
        s.created.dek.fill(0)
        val newPassword = randomText()
        val reset = Password.fromChars(newPassword).use {
            service.resetPassword(s.created.keyfile, s.created.recoveryKey, it)
        }.keyfileOnly()
        assertContentEquals(expected, unlockPass(reset, newPassword))
    }

    @Test
    fun resetPasswordNeedsTheRightRecoveryKey() {
        val s = setup()
        RecoveryKey.generate(sodium).use { other ->
            assertFailsWith<CryptoException.WrongRecoveryKey> {
                Password.fromChars(randomText()).use { service.resetPassword(s.created.keyfile, other, it) }
            }
        }
    }
}
