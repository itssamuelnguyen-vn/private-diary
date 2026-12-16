package app.privatediary.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidBackupEngine
import app.privatediary.data.backup.AndroidRestoreReader
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.backup.AttachmentSweep
import app.privatediary.data.backup.BackupSettingsSource
import app.privatediary.data.backup.RoomBackupSource
import app.privatediary.data.backup.RoomRestoreTransactions
import app.privatediary.data.db.SecureSettingEntity
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.BackupPasswordTries
import app.privatediary.domain.DeleteResult
import app.privatediary.domain.Restore
import app.privatediary.domain.RestoreMode
import app.privatediary.security.SessionManager
import app.privatediary.shared.attachment.AttachmentCipher
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSource
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.Sodium
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 4b-3 on the phone (SPEC 7.5, test 10.2): a backup restored into a real SQLCipher database by Gộp and Thay thế,
 * with its images (format 6.4) read back exactly; a file that breaks half-way or a lock leaves the database and the
 * image folder exactly as they were; Thay thế keeps settings_secure; a backup of schema 1 restores into schema 2;
 * orphan image files are swept when the database opens.
 */
@RunWith(AndroidJUnit4::class)
class RestoreInstrumentedTest {
    private val fileName = "test-restore-" + Uuid7.generate() + ".db"
    private val now = 1_800_000_000_000L
    private val sodium = Sodium.primitives
    private val attDir = File(TestApp.context.cacheDir, "test-att-" + Uuid7.generate())
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private val dek = sodium.randomBytes(32)
    private val files = AttachmentFiles(attDir)
    private val documents = BytesDocuments()
    private val outside = FakeDisplayOutside()
    private val uri = "content://test/backup.pdbak"

    // TEST FIXTURE ONLY — random keys of this test, not real secrets
    private val passKek = sodium.randomBytes(32)
    private val salt = sodium.randomBytes(16)
    private val recoveryKek = sodium.randomBytes(32)

    private fun secret() = BackupSecret.WithKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek)

    private fun restore() = Restore(
        AndroidRestoreReader(),
        documents,
        RoomRestoreTransactions(holder),
        files,
        SecureSettings(holder),
        BackupPasswordTries(documents, TestApp.get(), TestApp.get(), Dispatchers.IO),
        session,
        Dispatchers.IO,
        showSettings = outside::apply,
    )

    @Before
    fun setUp() {
        attDir.mkdirs()
        session = SessionManager()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName, clock = { now }, attachmentsDir = attDir)
        installDataLayer(session, AutosaveRegistry(), holder)
        unlock()
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(fileName)
        attDir.deleteRecursively()
    }

    private fun unlock() = check(session.open(dek.copyOf(), session.lockGeneration()))

    private fun relock() {
        session.lock()
        check(session.awaitCleanup(5_000))
        unlock()
    }

    /** Two entries, one with an image and a tag; the backup of it is put at [uri]. */
    private suspend fun diaryAndBackup(schema1: Boolean = false): ByteArray {
        val entries = EntryRepository(holder, clock = { now })
        val e1 = entries.create(title = "Có ảnh", body = "nội dung")
        entries.create(title = "Không ảnh", body = "khác")
        val tag = TagRepository(holder).getOrCreate("Gia đình")
        TagRepository(holder).attach(e1.id, tag.id)
        addImage(e1.id, Uuid7.generate(), sodium.randomBytes(50_000))
        val display = BackupSettingsSource(SecureSettings(holder), outside)
        val source = { RoomBackupSource(holder, files, "test", { now }, display) }
        val engine = AndroidBackupEngine(if (schema1) ({ SchemaOne(source()) }) else source)
        val keys = BackupWrapKeys.FromKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek)
        return ByteArrayOutputStream().also { engine.write(it, keys) }.toByteArray().also { documents.files[uri] = it }
    }

    private suspend fun ids(): Set<String> = holder.withDb { db ->
        db.query("SELECT id FROM entries", emptyArray()).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    private suspend fun images(): Map<String, ByteArray> = holder.withDb { db ->
        db.query("SELECT id, file_name, file_key FROM attachments", emptyArray()).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0), files.read(c.getString(1), c.getString(0), c.getBlob(2)))
            }
        }
    }

    private fun filesOnDisk() = attDir.list()?.toSet().orEmpty()

    @Test
    fun replaceRestoresExactlyTheBackupAndKeepsSettingsSecure() = runBlocking<Unit> {
        diaryAndBackup()
        val before = ids()
        val imagesBefore = images()
        EntryRepository(holder, clock = { now }).create(title = "sau backup", body = "x")
        holder.withDb { it.secureSettingDao().put(SecureSettingEntity("kek_pass_copy", "kept")) }
        val r = restore()
        assertIs<Restore.OpenResult.Ready>(r.open(uri, secret()))
        assertIs<Restore.Result.Done>(r.run(RestoreMode.REPLACE))
        assertEquals(before, ids())
        val after = images()
        assertEquals(imagesBefore.keys, after.keys)
        imagesBefore.forEach { (id, bytes) -> assertContentEquals(bytes, after.getValue(id)) }
        assertEquals(1, filesOnDisk().size, "the replaced image file is deleted after the commit")
        assertEquals("kept", holder.withDb { it.secureSettingDao().get("kek_pass_copy") })
    }

    @Test
    fun onlyReplaceTakesTheDisplaySettingsOfTheBackup() = runBlocking<Unit> {
        val settings = SecureSettings(holder)
        settings.put("mood_enabled", "false")
        outside.values = mapOf("theme" to "dark")
        diaryAndBackup()
        settings.put("mood_enabled", "true")
        settings.put("week_start", "sunday")
        outside.values = mapOf("theme" to "light", "language" to "vi")
        val r = restore()
        r.open(uri, secret())
        assertIs<Restore.Result.Done>(r.run(RestoreMode.MERGE))
        assertEquals("true", settings.get("mood_enabled"))
        assertEquals("light", outside.values["theme"])
        r.open(uri, secret())
        assertIs<Restore.Result.Done>(r.run(RestoreMode.REPLACE))
        assertEquals("false", settings.get("mood_enabled"))
        assertEquals("sunday", settings.get("week_start"), "the backup does not carry it")
        assertEquals(mapOf("theme" to "dark", "language" to "vi"), outside.values)
    }

    @Test
    fun theRestoreCanWriteNothingElseIntoTheSettings() = runBlocking<Unit> {
        val forbidden = listOf("kek_pass_copy" to "x", "accessibility_trusted" to "x", "week_start" to "friday")
        for ((key, value) in forbidden) {
            assertFailsWith<IllegalArgumentException> {
                RoomRestoreTransactions(holder).inTransaction { it.putDisplaySetting(key, value) }
            }
            assertNull(SecureSettings(holder).get(key))
        }
    }

    @Test
    fun mergeAddsTheMissingEntries() = runBlocking<Unit> {
        diaryAndBackup()
        val before = ids()
        val gone = before.first()
        holder.withDb { it.openHelper.writableDatabase.execSQL("DELETE FROM entries WHERE id = ?", arrayOf(gone)) }
        val extra = EntryRepository(holder, clock = { now }).create(title = "chỉ trên máy", body = "x").id
        val r = restore()
        r.open(uri, secret())
        val done = assertIs<Restore.Result.Done>(r.run(RestoreMode.MERGE))
        assertEquals(before + extra, ids())
        assertEquals(1, done.report.added)
    }

    @Test
    fun aFileThatBreaksHalfWayChangesNothing() = runBlocking<Unit> {
        val file = diaryAndBackup()
        EntryRepository(holder, clock = { now }).create(title = "sau backup", body = "x")
        val before = ids()
        val diskBefore = filesOnDisk()
        val r = restore()
        r.open(uri, secret())
        documents.files[uri] = file.copyOf(file.size - 40) // the second pass hits the cut after the images
        assertEquals(Restore.Result.Failed(Restore.Failure.DAMAGED), r.run(RestoreMode.REPLACE))
        assertEquals(before, ids())
        assertEquals(diskBefore, filesOnDisk(), "the image files written by the restore are deleted")
        assertFalse(r.hasInterrupted())
    }

    @Test
    fun aLockHalfWayChangesNothingAndIsReportedAtTheNextUnlock() = runBlocking<Unit> {
        val file = diaryAndBackup()
        EntryRepository(holder, clock = { now }).create(title = "sau backup", body = "x")
        val before = ids()
        val diskBefore = filesOnDisk()
        val r = restore()
        r.open(uri, secret())
        documents.afterBytes = file.size * 3 / 4 to { session.lock() } // inside the image, after the entries
        assertEquals(Restore.Result.Interrupted, r.run(RestoreMode.REPLACE))
        assertEquals(diskBefore, filesOnDisk(), "the image files written by the restore are deleted")
        check(session.awaitCleanup(5_000))
        unlock()
        assertEquals(before, ids())
        assertTrue(r.takeInterrupted())
    }

    @Test
    fun aBackupOfSchemaOneRestoresIntoSchemaTwo() = runBlocking<Unit> {
        diaryAndBackup(schema1 = true)
        val before = ids()
        val r = restore()
        val ready = assertIs<Restore.OpenResult.Ready>(r.open(uri, secret()))
        assertEquals(2, ready.summary.entries)
        assertIs<Restore.Result.Done>(r.run(RestoreMode.REPLACE))
        assertEquals(before, ids())
    }

    @Test
    fun orphanImageFilesAreSweptWhenTheDatabaseOpens() = runBlocking<Unit> {
        diaryAndBackup()
        val kept = filesOnDisk()
        val orphan = File(attDir, Uuid7.generate().replace("-", "") + ".bin").apply {
            writeBytes(byteArrayOf(1))
            setLastModified(System.currentTimeMillis() - AttachmentSweep.GRACE_MS - 60_000)
        }
        relock()
        ids() // opens the database
        assertFalse(orphan.exists())
        assertEquals(kept, filesOnDisk())
    }

    /** As phase 3 will store an image: the encrypted file first, then its row with a fresh key (SPEC 3.4, 6.4). */
    private suspend fun addImage(entryId: String, id: String, image: ByteArray) {
        val fileKey = sodium.randomBytes(AttachmentCipher.KEY_BYTES)
        val name = Uuid7.generate().replace("-", "")
        File(attDir, "$name.bin").writeBytes(AttachmentCipher(sodium).encrypt(fileKey, id, image))
        holder.withDb { db ->
            val row = ContentValues().apply {
                put("id", id)
                put("entry_id", entryId)
                put("kind", "image")
                put("mime", "image/jpeg")
                put("file_name", name)
                put("file_key", fileKey)
                put("size_bytes", image.size.toLong())
                put("sha256", app.privatediary.shared.crypto.Sha256(sodium).hash(image).toHex())
                put("position", 0)
                put("created_at", now)
            }
            db.openHelper.writableDatabase.insert("attachments", SQLiteDatabase.CONFLICT_ABORT, row)
        }
    }

    private fun ByteArray.toHex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** The backup of a phone still on database schema 1 (safety addition 3 of the 4b plan). */
    private class SchemaOne(private val source: BackupSource) : BackupSource by source {
        override fun manifest() = source.manifest().copy(schemaVersion = 1)
    }

    /** Documents held in memory; [afterBytes] runs an action once that many bytes of an input were read. */
    private class BytesDocuments : BackupDocuments {
        val files = mutableMapOf<String, ByteArray>()
        var afterBytes: Pair<Int, () -> Unit>? = null

        override fun openOutput(uri: String): OutputStream = error("not used")

        override fun openInput(uri: String): InputStream {
            val stream = ByteArrayInputStream(files.getValue(uri))
            val hook = afterBytes ?: return stream
            return object : FilterInputStream(stream) {
                var read = 0

                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                    read += maxOf(it, 0)
                    if (read >= hook.first && afterBytes != null) {
                        afterBytes = null
                        hook.second()
                    }
                }
            }
        }

        override fun delete(uri: String) = DeleteResult.FAILED

        override fun keep(uri: String) = Unit

        override fun release(uri: String) = Unit

        override fun displayName(uri: String): String? = null
    }
}
