package app.privatediary.shared.backup

import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Golden file (SPEC 7.2, 10.1): `fixtures/backup-v1.pdbak` was written ONCE by format version 1 and is committed.
 * Every later version of the app must still read it, with the password and with the recovery key below.
 *
 * Regenerate only on purpose (it is a compatibility promise): `gradlew.bat :shared:jvmTest -PregenerateGolden
 * --tests *BackupGoldenTest*`.
 */
class BackupGoldenTest {
    @Test
    fun formatVersion1StaysReadable() {
        val file = assertNotNull(javaClass.getResourceAsStream(RESOURCE), "missing $RESOURCE").use { it.readBytes() }
        for (secret in listOf(
            BackupSecret.WithPassword(Password.fromChars(PASSWORD)),
            BackupSecret.WithRecoveryKey(RecoveryKey.parse(recoveryKey().toDisplayString())),
        )) {
            val verified = BackupReader().verify(file.inputStream(), secret)
            assertEquals(2, verified.summary.entries)
            assertEquals("2024-02-29", verified.summary.firstDate)
            assertEquals("2026-12-03", verified.summary.lastDate)
            val sink = RecordingSink()
            verified.key.use { BackupReader().read(file.inputStream(), it, sink) }
            val expected = goldenSource()
            assertEquals(expected.entries, sink.entries)
            assertEquals(expected.tags, sink.tags)
            assertEquals(expected.templates, sink.templates)
            assertEquals(expected.settings, sink.settings)
            assertContentEquals(IMAGE, sink.attachments.getValue(ATTACHMENT_ID))
            assertEquals(1, sink.commits)
        }
    }

    /**
     * Writes the fixture; runs only with `-PregenerateGolden` (Gradle passes the output path). NEVER overwrites: if
     * the file exists, it fails and writes nothing (delete the old file by hand, on purpose).
     */
    @Test
    fun regenerate() {
        val out = System.getProperty("backup.golden.out") ?: return
        val file = File(out)
        refuseExisting(file)
        val keys = BackupWrapKeys.FromPassword(Password.fromChars(PASSWORD), TEST_KDF, recoveryKek(recoveryKey()))
        file.parentFile.mkdirs()
        writeNew(file) { BackupWriter().write(it, goldenSource(), keys, CREATED_AT) }
    }

    private companion object {
        const val RESOURCE = "/fixtures/backup-v1.pdbak"
        const val CREATED_AT = 1_764_480_000_000L

        /** PUBLIC TEST FIXTURE (SPEC 6.7 exception): the password of the golden file, not a real secret. */
        // TEST FIXTURE ONLY — not a real secret
        const val PASSWORD = "golden-fixture: mật khẩu thử"

        /** PUBLIC TEST FIXTURE: the recovery key of the golden file is the bytes 0..31. */
        // TEST FIXTURE ONLY — not a real secret
        fun recoveryKey(): RecoveryKey = RecoveryKey.fromBytes(ByteArray(32) { it.toByte() }, Sodium.primitives)

        const val ATTACHMENT_ID = "0193a000-0000-7000-8000-000000000001"
        val IMAGE = "PUBLIC FIXTURE: not an image".encodeToByteArray()

        fun goldenSource(): MemorySource {
            val tag = BackupTag("0193a000-0000-7000-8000-0000000000a1", "Gia đình", 0xFF64B5F6.toInt())
            val e1 = BackupEntry(
                "0193a000-0000-7000-8000-0000000000e1", "2026-12-03", 420, 1_764_700_000_000L, 1_764_700_100_000L,
                "Nhật ký", "Hôm nay **trời đẹp**.\n\n- [ ] đi chợ", mood = 4, isFavorite = true, wordCount = 7,
                origin = "android", version = 3, tagIds = listOf(tag.id), attachmentIds = listOf(ATTACHMENT_ID),
            )
            val e2 = BackupEntry(
                "0193a000-0000-7000-8000-0000000000e2", "2024-02-29", -300, 1_709_200_000_000L, 1_709_200_000_000L,
                body = "Từ laptop", origin = "desktop", originDevice = "laptop-1", isDeleted = true,
                deletedAt = 1_709_300_000_000L,
            )
            val info = BackupAttachmentInfo(
                ATTACHMENT_ID, e1.id, "image", "image/jpeg", IMAGE.size.toLong(), sha256Hex(IMAGE), 1, 2, 0, CREATED_AT,
            )
            return MemorySource(
                entries = listOf(e1, e2),
                tags = listOf(tag),
                templates = listOf(BackupTemplate("0193a000-0000-7000-8000-0000000000b1", "Biết ơn", "# Ba điều", 0)),
                settings = BackupSettings(mapOf("theme" to "system", "font_scale" to "1.0")),
                attachments = linkedMapOf(info to IMAGE),
                createdAt = CREATED_AT,
            )
        }
    }
}
