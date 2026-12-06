package app.privatediary.shared.backup

import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * SPEC 7.3 (phase 4b-2): a backup written from the kept KEKs is checked right after it is written by opening it with
 * both KEKs: both wraps must open to the same BK, then the whole file is verified as with a password. No Argon2id runs
 * and neither the password nor the recovery key is needed.
 */
class BackupKeksVerifyTest {
    private val sodium = Sodium.primitives

    private class Keks(val pass: ByteArray, val salt: ByteArray, val recovery: ByteArray, val password: String)

    private fun keks(): Keks {
        val password = randomPasswordText()
        val salt = sodium.randomBytes(16)
        val pass = Password.fromChars(password).use { Argon2id().deriveKey(it, salt, TEST_KDF) }
        return Keks(pass, salt, recoveryKek(RecoveryKey.generate()), password)
    }

    private fun write(k: Keks, source: MemorySource = sampleSource()) =
        writeBackup(source, BackupWrapKeys.FromKeks(k.pass, k.salt, TEST_KDF, k.recovery))

    private fun verifyWithKeks(file: ByteArray, pass: ByteArray, recovery: ByteArray) =
        BackupReader().verify(ByteArrayInputStream(file), BackupSecret.WithKeks(pass, recovery))

    @Test
    fun `a backup written from the KEKs verifies with the same KEKs and reads back`() {
        val k = keks()
        val source = sampleSource()
        val file = write(k, source)
        verifyWithKeks(file, k.pass, k.recovery).use { verified ->
            assertEquals(source.manifest().counts.entries, verified.summary.entries)
            val sink = RecordingSink()
            BackupReader().read(ByteArrayInputStream(file), verified.key, sink)
            assertEquals(source.entries, sink.entries)
            assertEquals(source.tags, sink.tags)
            assertEquals(1, sink.commits)
        }
        verifyWith(file, k.password).close()
    }

    @Test
    fun `a wrong KEK_pass or KEK_rec is reported as such`() {
        val k = keks()
        val file = write(k)
        assertFailsWith<BackupException.WrongPassword> { verifyWithKeks(file, sodium.randomBytes(32), k.recovery) }
        assertFailsWith<BackupException.WrongRecoveryKey> { verifyWithKeks(file, k.pass, sodium.randomBytes(32)) }
    }

    @Test
    fun `two wraps that open to different keys are refused`() {
        // The same KEKs, two backups: each has its own BK. Header with the pass wrap of one and the recovery wrap of
        // the other (same length, so the header length field stays right).
        val k = keks()
        val a = write(k)
        val b = write(k)
        val mixed = withRecoveryWrapOf(a, b)
        assertFailsWith<BackupException.Corrupted> { verifyWithKeks(mixed, k.pass, k.recovery) }
    }

    @Test
    fun `the KEKs given are neither wiped nor kept`() {
        val k = keks()
        val file = write(k)
        val pass = k.pass.copyOf()
        val recovery = k.recovery.copyOf()
        verifyWithKeks(file, k.pass, k.recovery).close()
        assertContentEquals(pass, k.pass)
        assertContentEquals(recovery, k.recovery)
        assertEquals("BackupSecret.WithKeks(***)", BackupSecret.WithKeks(k.pass, k.recovery).toString())
    }

    /** [file] with the `wrap_recovery` object of [other]'s header. */
    private fun withRecoveryWrapOf(file: ByteArray, other: ByteArray): ByteArray {
        val key = "\"wrap_recovery\":"
        fun headerOf(bytes: ByteArray) = String(bytes, 0, streamStart(bytes) - 0, Charsets.ISO_8859_1)
        val mine = headerOf(file)
        val theirs = headerOf(other)
        fun wrap(text: String): String {
            val start = text.indexOf(key)
            return text.substring(start, text.indexOf('}', start) + 1)
        }
        val replaced = mine.replace(wrap(mine), wrap(theirs))
        check(replaced.length == mine.length && replaced != mine)
        return replaced.toByteArray(Charsets.ISO_8859_1) + file.copyOfRange(mine.length, file.size)
    }
}
