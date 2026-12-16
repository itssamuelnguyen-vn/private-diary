package app.privatediary.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidBackupEngine
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.backup.BackupSettingsSource
import app.privatediary.data.backup.RoomBackupSource
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.attachment.AttachmentCipher
import app.privatediary.shared.backup.BackupReader
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSink
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 4b-2 on the phone (SPEC 7.1, 7.3): the diary in a real SQLCipher database, with an encrypted image file
 * (SPEC 6.4), written as a `.pdbak` from the kept KEKs, checked with them, and read back exactly. A lock stops the
 * backup instead of letting it read a closed database.
 */
@RunWith(AndroidJUnit4::class)
class BackupSourceInstrumentedTest {
    private val fileName = "test-backup-" + Uuid7.generate() + ".db"
    private val now = 1_800_000_000_000L
    private val sodium = Sodium.primitives
    private val attDir = File(TestApp.context.cacheDir, "test-att-" + Uuid7.generate())
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private val dek = sodium.randomBytes(32)

    // TEST FIXTURE ONLY — random keys of this test, not real secrets
    private val passKek = sodium.randomBytes(32)
    private val salt = sodium.randomBytes(16)
    private val recoveryKek = sodium.randomBytes(32)

    private fun engine() = AndroidBackupEngine({
        val display = BackupSettingsSource(SecureSettings(holder), FakeDisplayOutside(mapOf("theme" to "dark")))
        RoomBackupSource(holder, AttachmentFiles(attDir), "test", { now }, display)
    })

    private fun keys() = BackupWrapKeys.FromKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek)

    private fun check() = BackupSecret.WithKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek)

    @Before
    fun setUp() {
        attDir.mkdirs()
        session = SessionManager()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName, clock = { now })
        installDataLayer(session, AutosaveRegistry(), holder)
        session.open(dek.copyOf(), session.lockGeneration())
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(fileName)
        attDir.deleteRecursively()
    }

    @Test
    fun theWholeDiaryIsWrittenCheckedWithTheKeptKeksAndReadBackExactly() = runBlocking<Unit> {
        val entries = EntryRepository(holder, clock = { now })
        val tags = TagRepository(holder)
        val withImage = entries.create(title = "Có ảnh", body = "nội dung")
        val plain = entries.create(title = "Không ảnh", body = "khác")
        val tag = tags.getOrCreate("Gia đình")
        tags.attach(withImage.id, tag.id)
        val image = sodium.randomBytes(100_000)
        val attachmentId = Uuid7.generate()
        addImage(withImage.id, attachmentId, image)
        SecureSettings(holder).put("mood_enabled", "false")
        SecureSettings(holder).put("kek_pass_copy", "never in a backup")

        val file = ByteArrayOutputStream().also { engine().write(it, keys()) }.toByteArray()
        val summary = engine().verify(ByteArrayInputStream(file), check())
        assertEquals(2, summary.entries)
        assertEquals(1, summary.attachments)
        assertEquals(1, summary.tags)

        val sink = CollectingSink()
        BackupReader().verify(ByteArrayInputStream(file), check()).use {
            BackupReader().read(ByteArrayInputStream(file), it.key, sink)
        }
        assertEquals(setOf(withImage.id, plain.id), sink.entries.map { it.id }.toSet())
        val written = sink.entries.single { it.id == withImage.id }
        assertEquals("Có ảnh", written.title)
        assertEquals(listOf(tag.id), written.tagIds)
        assertEquals(listOf(attachmentId), written.attachmentIds)
        assertContentEquals(image, sink.images.getValue(attachmentId))
        assertEquals(mapOf("theme" to "dark", "mood_enabled" to "false"), sink.settings.values)
        assertTrue(sink.committed)
    }

    @Test
    fun aLockStopsTheBackup() = runBlocking<Unit> {
        EntryRepository(holder, clock = { now }).create(title = "t", body = "b")
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertFailsWith<SessionLockedException> { engine().write(ByteArrayOutputStream(), keys()) }
    }

    /** As phase 3 will store an image: the encrypted file first, then its row with a fresh key (SPEC 3.4, 6.4). */
    private suspend fun addImage(entryId: String, id: String, image: ByteArray) {
        val fileKey = sodium.randomBytes(AttachmentCipher.KEY_BYTES)
        val name = Uuid7.generate().replace("-", "")
        File(attDir, "$name.bin").writeBytes(AttachmentCipher(sodium).encrypt(fileKey, id, image))
        val sha = Sha256(sodium).hash(image).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        holder.withDb { db ->
            val row = ContentValues().apply {
                put("id", id)
                put("entry_id", entryId)
                put("kind", "image")
                put("mime", "image/jpeg")
                put("file_name", name)
                put("file_key", fileKey)
                put("size_bytes", image.size.toLong())
                put("sha256", sha)
                put("position", 0)
                put("created_at", now)
            }
            db.openHelper.writableDatabase.insert("attachments", SQLiteDatabase.CONFLICT_ABORT, row)
        }
    }

    private class CollectingSink : BackupSink {
        val entries = mutableListOf<BackupEntry>()
        val images = mutableMapOf<String, ByteArray>()
        var settings = BackupSettings()
        var committed = false

        override fun begin(manifest: BackupManifest) = Unit

        override fun tag(tag: BackupTag) = Unit

        override fun template(template: BackupTemplate) = Unit

        override fun settings(settings: BackupSettings) {
            this.settings = settings
        }

        override fun entry(entry: BackupEntry) {
            entries += entry
        }

        override fun attachment(info: BackupAttachmentInfo, data: InputStream) {
            images[info.id] = data.readBytes()
        }

        override fun commit() {
            committed = true
        }

        override fun abort() = Unit
    }
}
