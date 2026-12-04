package app.privatediary.shared.container

import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.passwordKeys
import app.privatediary.shared.backup.randomPasswordText
import app.privatediary.shared.backup.sampleSource
import app.privatediary.shared.backup.verifyWith
import app.privatediary.shared.backup.writeBackup
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.newPassword
import app.privatediary.shared.transfer.passwordWrap
import app.privatediary.shared.transfer.samplePackage
import app.privatediary.shared.transfer.writePackage
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** SPEC 7.2, 5.4: the u16 version after the magic. Only a version above 1 means "from a newer app". */
class ContainerPrefixTest {
    private val pw = randomPasswordText()
    private val backup = writeBackup(sampleSource(1_000), passwordKeys(pw, RecoveryKey.generate()))
    private val pkg = writePackage(samplePackage(1_000), passwordWrap(newPassword()))

    private fun withVersion(file: ByteArray, version: Int) = file.copyOf().also {
        it[4] = (version ushr 8).toByte()
        it[5] = version.toByte()
    }

    @Test
    fun `reports version 0 of a backup as corrupted, not as a newer version`() {
        assertFailsWith<BackupException.Corrupted> { verifyWith(withVersion(backup, 0), pw) }
    }

    @Test
    fun `reports version 0 of a package as corrupted, not as a newer version`() {
        assertFailsWith<PackageException.Corrupted> {
            PackageReader().wrapMethod(ByteArrayInputStream(withVersion(pkg, 0)))
        }
    }

    @Test
    fun `reports version 2 as a newer version in both formats`() {
        // Regression guard: already the behaviour before the version 0 fix.
        val newerBackup = assertFailsWith<BackupException.NewerVersion> { verifyWith(withVersion(backup, 2), pw) }
        assertEquals(2, newerBackup.version)
        assertEquals(
            2,
            assertFailsWith<PackageException.NewerVersion> {
                PackageReader().wrapMethod(ByteArrayInputStream(withVersion(pkg, 2)))
            }.version,
        )
    }
}
