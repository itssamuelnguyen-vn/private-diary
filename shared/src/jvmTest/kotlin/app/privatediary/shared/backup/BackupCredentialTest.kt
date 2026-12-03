package app.privatediary.shared.backup

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.RecoveryKey
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** Wrong password, wrong recovery key, mistyped check group. */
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

    @Test
    fun wrongCheckGroupIsATypoBeforeAnyKeyDerivation() {
        val typed = recovery.toDisplayString()
        val last = typed.last()
        val mistyped = typed.dropLast(1) + (if (last == 'A') 'B' else 'A')
        assertFailsWith<CryptoException.RecoveryKeyTypo> { RecoveryKey.parse(mistyped) }
    }
}
