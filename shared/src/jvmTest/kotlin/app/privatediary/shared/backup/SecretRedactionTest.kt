package app.privatediary.shared.backup

import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.shared.transfer.PackageWrap
import app.privatediary.shared.transfer.newPassword
import app.privatediary.shared.transfer.newPhone
import app.privatediary.shared.transfer.passwordSecret
import app.privatediary.shared.transfer.passwordWrap
import app.privatediary.shared.transfer.samplePackage
import app.privatediary.shared.transfer.verifyPackage
import app.privatediary.shared.transfer.writePackage
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * CONVENTION §3.3: every class holding a secret prints a redacted toString, so a later String field or a switch to
 * `data class` cannot leak a key through a log or a crash message.
 */
class SecretRedactionTest {
    private val recovery = RecoveryKey.generate()
    private val pw = randomPasswordText()

    @Test
    fun `redacts the backup key and the verified result`() {
        val file = writeBackup(sampleSource(1_000), passwordKeys(pw, recovery))
        verifyWith(file, pw).use { verified ->
            assertEquals("BackupKey(***)", verified.key.toString())
            assertEquals("Verified(summary=${verified.summary}, key=***)", verified.toString())
        }
    }

    @Test
    fun `redacts the backup wrap keys and secrets`() {
        val kek = Sodium.primitives.randomBytes(32)
        val salt = Sodium.primitives.randomBytes(16)
        assertEquals("BackupWrapKeys.FromPassword(***)", passwordKeys(pw, recovery).toString())
        assertEquals("BackupWrapKeys.FromKeks(***)", BackupWrapKeys.FromKeks(kek, salt, TEST_KDF, kek).toString())
        assertEquals("BackupSecret.WithPassword(***)", BackupSecret.WithPassword(Password.fromChars(pw)).toString())
        assertEquals("BackupSecret.WithRecoveryKey(***)", BackupSecret.WithRecoveryKey(recovery).toString())
    }

    @Test
    fun `redacts the package secrets, wraps and verified result`() {
        val transfer = newPassword()
        assertEquals("PackageSecret.TransferPassword(***)", passwordSecret(transfer).toString())
        assertEquals("PackageWrap.TransferPassword(***)", passwordWrap(transfer).toString())
        newPhone().use { phone ->
            assertEquals("PackageSecret.DeviceKey(***)", PackageSecret.DeviceKey(phone).toString())
            assertEquals("PackageWrap.ToDevice(***)", PackageWrap.ToDevice(phone.publicKey).toString())
        }
        val file = writePackage(samplePackage(1_000), passwordWrap(transfer))
        verifyPackage(file, passwordSecret(transfer)).use { verified ->
            assertEquals("VerifiedPackage(summary=${verified.summary}, key=***)", verified.toString())
        }
    }
}
