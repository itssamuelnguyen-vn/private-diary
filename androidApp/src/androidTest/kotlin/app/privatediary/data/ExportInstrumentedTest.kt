package app.privatediary.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.export.MarkdownZip
import app.privatediary.data.export.RoomExportSource
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.DeleteResult
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.Reauthenticated
import app.privatediary.security.SessionManager
import app.privatediary.shared.attachment.AttachmentCipher
import app.privatediary.shared.crypto.Sodium
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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
 * Phase 3e-2 on the phone (SPEC 4.5, 4.15): the diary of a real SQLCipher database with an encrypted photo, exported
 * as Markdown without the trash, and without any new file in the folders of the app; a lock stops it.
 */
@RunWith(AndroidJUnit4::class)
class ExportInstrumentedTest {
    private val fileName = "test-export-" + Uuid7.generate() + ".db"
    private val now = 1_800_000_000_000L
    private val sodium = Sodium.primitives
    private val attDir = File(TestApp.context.cacheDir, "test-att-" + Uuid7.generate())
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private val document = OneDocument()

    @Before
    fun setUp() {
        attDir.mkdirs()
        session = SessionManager()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName, clock = { now }, attachmentsDir = attDir)
        installDataLayer(session, AutosaveRegistry(), holder)
        // TEST FIXTURE ONLY — a random key of this test, not a real secret
        session.open(sodium.randomBytes(32), session.lockGeneration())
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(fileName)
        attDir.deleteRecursively()
    }

    private fun export() = ExportMarkdown(
        RoomExportSource(holder, AttachmentFiles(attDir)),
        MarkdownZip(),
        document,
        SecureSettings(holder),
        session,
        Dispatchers.IO,
    )

    private fun appFiles() = TestApp.context.dataDir.walk().filter(File::isFile).map { it.path }.toSet()

    @Test
    fun theDiaryIsExportedWithoutTheTrashAndWithoutAFileOfTheApp() = runBlocking<Unit> {
        val entries = EntryRepository(holder, clock = { now })
        val tags = TagRepository(holder)
        val kept = entries.create(title = "Đi biển", body = "nội dung")
        tags.attach(kept.id, tags.getOrCreate("Gia đình").id)
        entries.moveToTrash(entries.create(title = "Trong thùng rác", body = "bí mật").id)
        val photo = sodium.randomBytes(200_000)
        addImage(kept.id, photo)

        val before = appFiles()
        val done = assertIs<ExportMarkdown.Result.Done>(export().run("content://test/1", null, Reauthenticated()))
        assertEquals(before, appFiles(), "the export made a file of the app")
        assertEquals(1, done.report.entries)
        assertEquals(1, done.report.photos)
        val files = unzip(document.bytes.toByteArray())
        val date = kept.entryDate
        assertEquals(setOf("$date-di-bien.md", "photos/$date-di-bien-1.jpg"), files.keys)
        assertContentEquals(photo, files["photos/$date-di-bien-1.jpg"])
        assertTrue("tags: [\"Gia đình\"]" in files.getValue("$date-di-bien.md").decodeToString())
    }

    @Test
    fun aLockStopsTheExportAndDeletesTheDocument() = runBlocking<Unit> {
        val entries = EntryRepository(holder, clock = { now })
        repeat(3) { entries.create(title = "bài $it", body = "x") }
        document.onWrite = { session.lock() }
        assertIs<ExportMarkdown.Result.Failed>(export().run("content://test/1", null, Reauthenticated()))
        assertTrue(document.deleted)
    }

    @Test
    fun everyPageOfALongDiaryIsExported() = runBlocking<Unit> {
        val entries = EntryRepository(holder, clock = { now })
        repeat(MORE_THAN_A_PAGE) { entries.create(title = "bài $it", body = "x") }
        val done = assertIs<ExportMarkdown.Result.Done>(export().run("content://test/1", null, Reauthenticated()))
        assertEquals(MORE_THAN_A_PAGE, done.report.entries)
        assertEquals(MORE_THAN_A_PAGE, unzip(document.bytes.toByteArray()).size)
    }

    @Test
    fun anEntryInTheTrashIsNotExported() = runBlocking<Unit> {
        val entries = EntryRepository(holder, clock = { now })
        val id = entries.create(title = "t", body = "b").id
        entries.moveToTrash(id)
        assertNull(RoomExportSource(holder, AttachmentFiles(attDir)).entry(id))
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
            }
        }
    }

    private suspend fun addImage(entryId: String, image: ByteArray) {
        val id = Uuid7.generate()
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
                put("sha256", "0".repeat(64))
                put("position", 0)
                put("created_at", now)
            }
            db.openHelper.writableDatabase.insert("attachments", SQLiteDatabase.CONFLICT_ABORT, row)
        }
    }

    private companion object {
        /** RoomExportSource reads 200 at a time. */
        const val MORE_THAN_A_PAGE = 201
    }

    /** The document the user chose, in memory. */
    private class OneDocument : BackupDocuments {
        val bytes = ByteArrayOutputStream()
        var deleted = false
        var onWrite: () -> Unit = {}

        override fun openOutput(uri: String): OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                bytes.write(b)
                onWrite()
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                bytes.write(b, off, len)
                onWrite()
            }
        }

        override fun openInput(uri: String): InputStream = error("not used")

        override fun delete(uri: String): DeleteResult {
            deleted = true
            return DeleteResult.DELETED
        }

        override fun keep(uri: String) = Unit

        override fun release(uri: String) = Unit

        override fun displayName(uri: String): String? = null

        override fun size(uri: String): Long = bytes.size().toLong()
    }
}
