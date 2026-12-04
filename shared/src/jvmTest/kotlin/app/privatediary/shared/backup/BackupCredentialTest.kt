package app.privatediary.shared.backup

import app.privatediary.shared.crypto.RecoveryKey
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * Wrong password, wrong recovery key. A mistyped check group never reaches the backup: [BackupSecret.WithRecoveryKey]
 * takes a parsed [RecoveryKey], and RecoveryKeyTest.typosAreReportedBeforeAnyKeyDerivation counts the KDF calls.
 */
class BackupCredentialTest {
    private val recovery = RecoveryKey.generate()
    private val file = writeBackup(sampleSource(1_000), passwordKeys(randomPasswordText(), recovery))

    @Test
    fun wrongPassword() {
        assertFailsWith<BackupException.WrongPassword> { verifyWith(file, randomPasswordText()) }
    }

    @Test
    fun wrongRecoveryKey() {
        assertFailsWith<BackupException.WrongRecoveryKey> { verifyWith(file, RecoveryKey.generate()) }
    }
}
