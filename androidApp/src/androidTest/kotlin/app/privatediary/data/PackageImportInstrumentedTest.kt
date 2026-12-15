package app.privatediary.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.backup.RoomRestoreTransactions
import app.privatediary.data.transfer.AndroidPackageImportReader
import app.privatediary.data.transfer.StatFsFreeSpace
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.DeleteResult
import app.privatediary.domain.ImportPackage
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageSource
import app.privatediary.shared.transfer.PackageWrap
import app.privatediary.shared.transfer.PackageWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 5d on the phone (SPEC 5.4): a `.pdpkg` written by the real `shared` writer is imported into a real SQLCipher
 * database: entries with origin 'desktop', tags by TagNames.key, images re-encrypted and read back exactly, found by
 * accent-free search (FTS5). Importing it again adds nothing; a package for a paired phone is refused; a lock
 * half-way leaves the database and the image folder as they were.
 */
@RunWith(AndroidJUnit4::class)
class PackageImportInstrumentedTest {
    private val fileName = "test-import-" + Uuid7.generate() + ".db"
    private val now = 1_800_000_000_000L
    private val sodium = Sodium.primitives
    private val attDir = File(TestApp.context.cacheDir, "test-att-" + Uuid7.generate())
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private val dek = sodium.randomBytes(32)
    private val files = AttachmentFiles(attDir)
    private val documents = BytesDocuments()
    private val uri = "content://test/PrivateDiary-20261215-0900.pdpkg"
    private val image = sodium.randomBytes(80_000)
    private val itemId = java.util.UUID.randomUUID().toString()

    // TEST FIXTURE ONLY — the transfer password of this test, not a real secret
    private val password = "chuyen-giao: thu nghiem 5d"

    private fun import() = ImportPackage(
        AndroidPackageImportReader(),
        documents,
        RoomRestoreTransactions(holder),
        files,
        SecureSettings(holder),
        session,
        StatFsFreeSpace(attDir),
        Dispatchers.IO,
    )

    @Before
    fun setUp() {
        attDir.mkdirs()
        session = SessionManager()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName, clock = { now }, attachmentsDir = attDir)
        installDataLayer(session, AutosaveRegistry(), holder)
        check(session.open(dek.copyOf(), session.lockGeneration()))
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(fileName)
        attDir.deleteRecursively()
    }

    /** Two items (one with an image and two tags, one of them already on the phone in another case). */
    private fun source(): PackageSource {
        val info = PackageAttachmentInfo(
            id = java.util.UUID.randomUUID().toString(), itemId = itemId, kind = "image", mime = "image/jpeg",
            size = image.size.toLong(), sha256 = hex(Sha256().hash(image)), createdAt = now,
        )
        val items = listOf(
            OutboxItem(
                itemId = itemId, entryDate = "2026-12-14", tzOffsetMin = 420, createdAt = now, updatedAt = now,
                title = "Đi biển Quy Nhơn", body = "Nước trong, cát trắng.", tags = listOf("du lịch", "Biển"),
                attachmentIds = listOf(info.id),
            ),
            OutboxItem(
                itemId = java.util.UUID.randomUUID().toString(), entryDate = "2026-12-15", tzOffsetMin = 420,
                createdAt = now, updatedAt = now, title = "Không ảnh", body = "khác",
            ),
        )
        return object : PackageSource {
            override fun manifest() = PackageManifest(
                appVersion = "test", createdAt = now, deviceId = "desktop-test",
                counts = PackageCounts(items.size, 1), attachments = listOf(info),
            )

            override fun items() = items.asSequence()

            override fun openAttachment(id: String): InputStream = ByteArrayInputStream(image)
        }
    }

    private fun writePackage(wrap: PackageWrap) {
        documents.files[uri] = ByteArrayOutputStream().also { PackageWriter().write(it, source(), wrap) }.toByteArray()
    }

    private fun passwordPackage() =
        writePackage(PackageWrap.TransferPassword(Password.fromChars(password), TestApp.FAST_KDF))

    private suspend fun openAndRun(): ImportPackage.Result {
        val import = import()
        assertIs<ImportPackage.OpenResult.Ready>(Password.fromChars(password).use { import.open(uri, it) })
        return import.run()
    }

    @Test
    fun aPackageIsImportedFoundBySearchAndItsImageReadsBackExactly() = runBlocking<Unit> {
        TagRepository(holder).getOrCreate("biển")
        passwordPackage()
        val done = assertIs<ImportPackage.Result.Done>(openAndRun())
        assertEquals(2, done.report.added)
        assertEquals(1, done.report.tagsCreated, "Biển matched the local biển; du lịch is new")
        val entries = EntryRepository(holder, clock = { now })
        val entry = checkNotNull(entries.get(itemId))
        assertEquals("desktop", entry.origin)
        assertEquals(listOf(itemId), entries.search("quy nhon").map { it.id }, "found without accents (FTS5)")
        val row = holder.withDb { db ->
            db.query("SELECT id, file_name, file_key FROM attachments WHERE entry_id = ?", arrayOf(itemId)).use {
                assertTrue(it.moveToFirst())
                Triple(it.getString(0), it.getString(1), it.getBlob(2))
            }
        }
        assertContentEquals(image, files.read(row.second, row.first, row.third))
    }

    @Test
    fun importingTheSamePackageAgainAddsNothing() = runBlocking<Unit> {
        passwordPackage()
        assertIs<ImportPackage.Result.Done>(openAndRun())
        val again = assertIs<ImportPackage.Result.Done>(openAndRun())
        assertEquals(0, again.report.added)
        assertEquals(2, again.report.skippedExisting)
        assertEquals(1, attDir.listFiles()!!.size, "no second image file")
    }

    @Test
    fun aPackageForAPairedPhoneIsRefused() = runBlocking<Unit> {
        SealedBox().generateKeyPair().use { writePackage(PackageWrap.ToDevice(it.publicKey.copyOf())) }
        assertEquals(ImportPackage.Inspected.ForPairedPhone, import().inspect(uri))
    }

    @Test
    fun aLockHalfWayLeavesTheDatabaseAndTheImageFolderAsTheyWere() = runBlocking<Unit> {
        passwordPackage()
        val import = import()
        assertIs<ImportPackage.OpenResult.Ready>(Password.fromChars(password).use { import.open(uri, it) })
        documents.afterBytes = documents.files.getValue(uri).size - 2_000 to { session.lock() }
        assertEquals(ImportPackage.Result.Interrupted, import.run())
        check(session.awaitCleanup(5_000))
        check(session.open(dek.copyOf(), session.lockGeneration()))
        val count = holder.withDb { db ->
            db.query("SELECT count(*) FROM entries", emptyArray()).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals(0, count, "rolled back")
        assertEquals(0, attDir.listFiles()!!.size, "no image file left")
        assertTrue(import.takeInterrupted(), "reported after the unlock")
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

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
