package app.privatediary.shared.backup

import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupSettings
import java.io.ByteArrayInputStream
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** SPEC 7.2, 7.4, 10.1 Backup: create → open with the password or the recovery key, same data, same SHA-256. */
class BackupRoundTripTest {
    private fun assertSameContent(source: MemorySource, sink: RecordingSink) {
        assertEquals(source.entries, sink.entries)
        assertEquals(source.tags, sink.tags)
        assertEquals(source.templates, sink.templates)
        assertEquals(source.settings, sink.settings)
        assertEquals(source.manifest(), sink.manifest)
        assertEquals(source.attachments.keys.map { it.id }, sink.attachments.keys.toList())
        for ((info, data) in source.attachments) {
            assertContentEquals(data, sink.attachments.getValue(info.id))
            assertEquals(info.sha256, sha256Hex(sink.attachments.getValue(info.id)))
        }
        assertEquals(1, sink.commits)
        assertEquals(0, sink.aborts)
    }

    @Test
    fun openWithThePassword() {
        val pw = randomPasswordText()
        val source = sampleSource()
        val file = writeBackup(source, passwordKeys(pw, RecoveryKey.generate()))
        val verified = verifyWith(file, pw)
        val s = verified.summary
        assertEquals(3, s.entries)
        assertEquals(2, s.attachments)
        assertEquals(2, s.tags)
        assertEquals(1, s.templates)
        assertEquals("2025-01-01", s.firstDate)
        assertEquals("2026-12-03", s.lastDate)
        val sink = RecordingSink()
        verified.key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        assertSameContent(source, sink)
    }

    @Test
    fun openWithTheRecoveryKeyTypedLowercaseWithDashes() {
        val recovery = RecoveryKey.generate()
        val typed = recovery.toDisplayString().lowercase().replace(' ', '-')
        val source = sampleSource()
        val file = writeBackup(source, passwordKeys(randomPasswordText(), recovery))
        val verified = verifyWith(file, RecoveryKey.parse(typed))
        val sink = RecordingSink()
        verified.key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        assertSameContent(source, sink)
    }

    @Test
    fun automaticBackupWithKeksAlreadyDerived() {
        // SPEC 7.3: KEK_pass (with its salt and parameters) and KEK_rec come from settings_secure.
        val pw = randomPasswordText()
        val salt = Sodium.primitives.randomBytes(16)
        val passKek = Password.fromChars(pw).use { Argon2id().deriveKey(it, salt, TEST_KDF) }
        val recovery = RecoveryKey.generate()
        val file = writeBackup(sampleSource(), BackupWrapKeys.FromKeks(passKek, salt, TEST_KDF, recoveryKek(recovery)))
        verifyWith(file, pw).key.close()
        verifyWith(file, recovery).key.close()
    }

    @Test
    fun `a wiped (all-zero) KEK never wraps a backup key`() {
        // Review 4b-1 #2: a KEK used after it was wiped would let anyone holding the file open it.
        val salt = Sodium.primitives.randomBytes(16)
        val live = Sodium.primitives.randomBytes(32)
        for (keys in listOf(
            BackupWrapKeys.FromKeks(ByteArray(32), salt, TEST_KDF, live),
            BackupWrapKeys.FromKeks(live, salt, TEST_KDF, ByteArray(32)),
            BackupWrapKeys.FromPassword(Password.fromChars(randomPasswordText()), TEST_KDF, ByteArray(32)),
        )) {
            assertFailsWith<CryptoException.InvalidInput>(keys.toString()) { writeBackup(sampleSource(1), keys) }
        }
    }

    @Test
    fun composedAndDecomposedPasswordsOpenTheSameBackup() {
        val nfc = Normalizer.normalize("mật khẩu " + randomHex(4), Normalizer.Form.NFC)
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)
        val file = writeBackup(sampleSource(1_000), passwordKeys(nfc, RecoveryKey.generate()))
        verifyWith(file, nfd).key.close()
    }

    /** docs/design/backup-speed.md: photos are compressed already; text is still compressed. */
    @Test
    fun photosAreNotCompressedAgainAndTextStillIs() {
        val size = 500_000
        val id = uuid()
        val entry = BackupEntry(id, "2026-12-17", 420, 1, 2, "Dài", "chữ ".repeat(size / 5), origin = "android")
        val photo = ByteArray(size)
        val info = attachment(id, photo)
        fun source(entry: BackupEntry, photos: Map<BackupAttachmentInfo, ByteArray>) =
            MemorySource(listOf(entry), emptyList(), emptyList(), BackupSettings(), photos)
        val pw = randomPasswordText()
        val keys = passwordKeys(pw, RecoveryKey.generate())

        assertTrue(writeBackup(source(entry, emptyMap()), keys).size < size / 10, "the text is not compressed")
        val whole = source(entry.copy(attachmentIds = listOf(info.id)), mapOf(info to photo))
        val file = writeBackup(whole, keys)
        assertTrue(file.size > size, "the photo was compressed")
        val sink = RecordingSink()
        verifyWith(file, pw).key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        assertSameContent(whole, sink)
    }

    @Test
    fun emptyBackup() {
        val pw = randomPasswordText()
        val empty = MemorySource(emptyList(), emptyList(), emptyList(), sampleSource(1).settings, emptyMap())
        val file = writeBackup(empty, passwordKeys(pw, RecoveryKey.generate()))
        val verified = verifyWith(file, pw)
        assertEquals(0, verified.summary.entries)
        assertNull(verified.summary.firstDate)
        val sink = RecordingSink()
        verified.key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        assertSameContent(empty, sink)
    }

    @Test
    fun headerHoldsNoDiaryMetadata() {
        // SPEC 7.2: no counts, dates or device name outside the encrypted part.
        val file = writeBackup(sampleSource(1_000), passwordKeys(randomPasswordText(), RecoveryKey.generate()))
        assertEquals("PDBK", file.copyOfRange(0, 4).decodeToString())
        assertEquals(1, ((file[4].toInt() and 0xFF) shl 8) or (file[5].toInt() and 0xFF))
        val json = file.copyOfRange(10, streamStart(file)).decodeToString()
        val keys = Json.parseToJsonElement(json).jsonObject.keys
        assertEquals(setOf("created_at", "kdf", "wrap_pass", "wrap_recovery"), keys)
    }
}
