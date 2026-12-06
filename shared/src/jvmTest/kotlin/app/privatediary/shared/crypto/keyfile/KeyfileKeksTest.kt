package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.TEST_KDF
import app.privatediary.shared.crypto.withBitFlipped
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.randomText
import app.privatediary.shared.crypto.sodium
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * SPEC 7.3 (phase 4b-2): the keyfile flows hand out the copies of KEK_pass (with its salt and parameters) and KEK_rec
 * that backups need, and a kept copy is checked against the CURRENT keyfile before use (review 4b-1 #1): one AEAD per
 * slot, never Argon2id, so a stale copy is found instead of silently wrapping backups with an old credential.
 */
class KeyfileKeksTest {
    private val service = KeyfileService(sodium)
    private val keks = KeyfileKeks(sodium)

    private class Setup(val password: String, val created: KeyfileService.Created)

    private fun setup(): Setup {
        val password = randomText()
        return Setup(password, Password.fromChars(password).use { service.create(it, TEST_KDF) })
    }

    private fun recoveryKekOf(key: RecoveryKey) = Kdf(sodium).derive(key.bytes, KdfContext.RECOVERY)

    @Test
    fun `a new keyfile comes with copies of both KEKs that match it`() {
        val s = setup()
        val kf = s.created.keyfile
        assertContentEquals(kf.pass.salt, s.created.passKek.salt)
        assertEquals(kf.kdf, s.created.passKek.params)
        assertTrue(keks.passCopyMatches(kf, s.created.passKek))
        assertContentEquals(recoveryKekOf(s.created.recoveryKey), s.created.recoveryKek)
        assertTrue(keks.recoveryKekMatches(kf, s.created.recoveryKek))
    }

    @Test
    fun `opening with the password gives the DEK and a copy of KEK_pass in one Argon2id run`() {
        val s = setup()
        val opened = Password.fromChars(s.password).use { service.openWithPassword(s.created.keyfile, it) }
        assertContentEquals(s.created.dek, opened.dek)
        assertTrue(keks.passCopyMatches(s.created.keyfile, opened.passKek))
        assertContentEquals(s.created.passKek.kek, opened.passKek.kek)
    }

    @Test
    fun `a wrong password opens nothing and hands out no copy`() {
        val s = setup()
        assertFailsWith<CryptoException.WrongPassword> {
            Password.fromChars(randomText()).use { service.openWithPassword(s.created.keyfile, it) }
        }
    }

    @Test
    fun `a password change hands out the new copy, and the old copy no longer matches`() {
        val s = setup()
        val newPassword = randomText()
        val changed = Password.fromChars(s.password).use { old ->
            Password.fromChars(newPassword).use { new -> service.changePassword(s.created.keyfile, old, new) }
        }
        assertTrue(keks.passCopyMatches(changed.keyfile, changed.passKek))
        assertFalse(keks.passCopyMatches(changed.keyfile, s.created.passKek), "stale copy found")
        assertTrue(keks.recoveryKekMatches(changed.keyfile, s.created.recoveryKek), "recovery slot unchanged")
        Password.fromChars(newPassword).use { service.openWithPassword(changed.keyfile, it) }.passKek.use { reopened ->
            assertContentEquals(changed.passKek.kek, reopened.kek)
        }
    }

    @Test
    fun `a password reset with the recovery key hands out copies of both KEKs`() {
        val s = setup()
        val reset = Password.fromChars(randomText()).use {
            service.resetPassword(s.created.keyfile, s.created.recoveryKey, it)
        }
        assertTrue(keks.passCopyMatches(reset.keyfile, reset.passKek))
        val recoveryKek = assertNotNull(reset.recoveryKek)
        assertTrue(keks.recoveryKekMatches(reset.keyfile, recoveryKek))
        reset.close()
        assertTrue(recoveryKek.all { it == 0.toByte() }, "closing wipes the copies")
    }

    @Test
    fun `the recovery key gives KEK_rec only if it opens this keyfile`() {
        val s = setup()
        assertContentEquals(s.created.recoveryKek, keks.recoveryKek(s.created.keyfile, s.created.recoveryKey))
        RecoveryKey.generate(sodium).use { other ->
            assertFailsWith<CryptoException.WrongRecoveryKey> { keks.recoveryKek(s.created.keyfile, other) }
        }
    }

    @Test
    fun `a copy with another salt, other parameters or another key does not match`() {
        val s = setup()
        val kf = s.created.keyfile
        val copy = s.created.passKek
        assertFalse(keks.passCopyMatches(kf, PassKekCopy(copy.kek.copyOf(), sodium.randomBytes(16), copy.params)))
        val otherParams = KdfParams.of(TEST_KDF.opsLimit + 1, TEST_KDF.memLimitBytes)
        assertFalse(keks.passCopyMatches(kf, PassKekCopy(copy.kek.copyOf(), copy.salt, otherParams)))
        assertFalse(keks.passCopyMatches(kf, PassKekCopy(sodium.randomBytes(32), copy.salt, copy.params)))
        assertFalse(keks.recoveryKekMatches(kf, sodium.randomBytes(32)))
        assertFalse(keks.passCopyMatches(setup().created.keyfile, copy), "copy of another keyfile")
    }

    @Test
    fun `a keyfile slot changed by one bit is not matched by the right copy`() {
        // Review 4b-2 #7: the check opens the slot itself, so a damaged slot is never "matched".
        val s = setup()
        val kf = s.created.keyfile
        val pass = kf.pass.wrapped
        val flipped = Sealed(pass.nonce, pass.ciphertext.withBitFlipped(3))
        val badPass = Keyfile(kf.kdf, PassSlot(kf.pass.salt, flipped), kf.recovery, kf.bio)
        assertFalse(keks.passCopyMatches(badPass, s.created.passKek))
        val rec = kf.recovery.wrapped
        val badRec = Keyfile(kf.kdf, kf.pass, RecoverySlot(Sealed(rec.nonce.withBitFlipped(0), rec.ciphertext)), kf.bio)
        assertFalse(keks.recoveryKekMatches(badRec, s.created.recoveryKek))
    }

    @Test
    fun `a rotated recovery key makes the old KEK_rec copy stale`() {
        val s = setup()
        val rotated = Password.fromChars(s.password).use { service.rotateRecoveryKey(s.created.keyfile, it) }
        assertFalse(keks.recoveryKekMatches(rotated.keyfile, s.created.recoveryKek))
        assertTrue(keks.recoveryKekMatches(rotated.keyfile, recoveryKekOf(rotated.recoveryKey)))
    }

    @Test
    fun `a closed copy is never checked`() {
        val s = setup()
        s.created.passKek.close()
        assertFailsWith<IllegalStateException> { keks.passCopyMatches(s.created.keyfile, s.created.passKek) }
    }
}
