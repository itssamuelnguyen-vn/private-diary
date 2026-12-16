package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.WrapMethod
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * SPEC 5.4 (phase 5d): pass 1 checks the whole package and shows the list; nothing is written until the user
 * confirms. Pass 2 runs in ONE transaction behind a marker (reported once after a lock or kill), after a free-space
 * check; a lock at any step leaves the diary and the attachment folder as they were and wipes the package key.
 * After an import the user is ASKED whether to delete the package file; it is never deleted otherwise.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportPackageTest {
    private val dispatcher = StandardTestDispatcher()
    private val session = SessionManager()
    private val store = FakeRestoreStore()
    private val transactions = FakeRestoreTransactions(store, session)
    private val files = FakeAttachmentStore()
    private val documents = FakeDocuments()
    private var free = Long.MAX_VALUE
    private var spaceError: RuntimeException? = null
    private val pkg = FakePackage(
        listOf(pkgItem("i1", att = listOf("a1")), pkgItem("i2")),
        mapOf(pkgImage("a1", "i1") to byteArrayOf(1, 2, 3)),
    )
    private val reader = FakePackageReader(pkg)
    private var ids = 0
    private val import = ImportPackage(
        reader, documents, transactions, files, StoreSettings(store, session), session,
        { spaceError?.let { throw it } ?: free }, dispatcher,
        newId = { "new-${ids++}" },
    )
    private val uri = "content://test/PrivateDiary-20261215-0900.pdpkg"

    // TEST FIXTURE ONLY — not a real secret
    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    // TEST FIXTURE ONLY — not a real secret
    private fun password() = Password.fromChars("chuyen-giao-thu")

    private suspend fun opened(): ImportPackage.OpenResult.Ready {
        documents.create(uri, "PrivateDiary-20261215-0900.pdpkg", byteArrayOf(1))
        return assertIs<ImportPackage.OpenResult.Ready>(import.open(uri, password()))
    }

    @Test
    fun `a checked package is imported in one transaction and the marker goes with it`() = runTest(dispatcher) {
        unlock()
        store.insertEntry(entry("i2"))
        val ready = opened()
        assertEquals(listOf("i1", "i2"), ready.preview.map { it.itemId })
        assertEquals(setOf("i2"), ready.alreadyHere, "the list marks what will be skipped")
        val commitsBefore = transactions.commits // the read-only check of the list
        var markerDuringRead: String? = null
        reader.duringRead = { if (it == 0) markerDuringRead = store.settings[ImportPackage.PENDING_KEY] }
        val done = assertIs<ImportPackage.Result.Done>(import.run())
        assertEquals(ImportReport(added = 1, skippedExisting = 1, attachments = 1, tagsCreated = 0), done.report)
        assertTrue(markerDuringRead != null, "the marker is committed before pass 2")
        assertNull(store.settings[ImportPackage.PENDING_KEY], "and removed with the import")
        assertEquals(commitsBefore + 1, transactions.commits, "one transaction")
        assertTrue(reader.opened.single().closed, "the package key is wiped")
        assertEquals(uri, done.uri)
        assertTrue(documents.exists(uri), "the package is never deleted without asking")
    }

    @Test
    fun `a package for a paired phone is refused before any key derivation`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "p.pdpkg", byteArrayOf(1))
        reader.method = WrapMethod.DEVICE
        assertEquals(ImportPackage.Inspected.ForPairedPhone, import.inspect(uri))
        assertEquals(ImportPackage.OpenResult.ForPairedPhone, import.open(uri, password()))
        assertEquals(0, reader.opens)
    }

    /**
     * Not counted toward the lock screen (SPEC 4.2, plan decision 4): [ImportPackage] is given no password gate or
     * attempt store at all (see its constructor), so this only checks the result and that the package stays closed.
     */
    @Test
    fun `a wrong transfer password is reported and keeps nothing`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "p.pdpkg", byteArrayOf(1))
        reader.openError = PackageException.WrongPassword()
        assertEquals(ImportPackage.OpenResult.WrongPassword, import.open(uri, password()))
        assertEquals(ImportPackage.Result.NotOpened, import.run())
    }

    @Test
    fun `the package key is wiped when measuring the free space fails`() = runTest(dispatcher) {
        // Review phase-5d #1: run() took the package out before measuring; an error or a cancellation there left
        // the key unwiped.
        unlock()
        opened()
        spaceError = IllegalStateException("test: StatFs failed")
        assertFailsWith<IllegalStateException> { import.run() }
        assertTrue(reader.opened.single().closed, "the package key was not wiped")
        assertNull(store.settings[ImportPackage.PENDING_KEY])
    }

    @Test
    fun `Argon2id without enough memory is reported as such`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "p.pdpkg", byteArrayOf(1))
        reader.openError = CryptoException.KdfFailed()
        assertEquals(ImportPackage.OpenResult.NotEnoughMemory, import.open(uri, password()))
    }

    @Test
    fun `a damaged package shows no list`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "p.pdpkg", byteArrayOf(1))
        for (error in listOf(PackageException.Corrupted("test"), PackageException.TooManyTags(inOneItem = true))) {
            reader.openError = error
            assertEquals(ImportPackage.OpenResult.Damaged, import.open(uri, password()))
        }
        assertEquals(ImportPackage.Result.NotOpened, import.run())
    }

    @Test
    fun `a lock during pass 1 stops it at the next read and keeps no key`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "p.pdpkg", byteArrayOf(1))
        reader.duringOpen = { session.lock() }
        assertFailsWith<SessionLockedException> { import.open(uri, password()) }
        unlock()
        assertEquals(ImportPackage.Result.NotOpened, import.run())
    }

    @Test
    fun `a lock while the list is shown wipes the package key`() = runTest(dispatcher) {
        unlock()
        opened()
        session.lock()
        assertTrue(reader.opened.single().closed)
        unlock()
        assertEquals(ImportPackage.Result.NotOpened, import.run())
    }

    @Test
    fun `a lock during pass 2 rolls back, deletes the new files, and is reported once`() = runTest(dispatcher) {
        unlock()
        opened()
        reader.duringRead = { if (it == 3) session.lock() } // before the image, after both items
        assertEquals(ImportPackage.Result.Interrupted, import.run())
        assertTrue(store.entries.isEmpty(), "rolled back")
        assertTrue(files.files.isEmpty(), "no file left")
        assertTrue(reader.opened.single().closed)
        unlock()
        assertTrue(import.hasInterrupted())
        assertTrue(import.takeInterrupted())
        assertFalse(import.takeInterrupted(), "reported once")
    }

    @Test
    fun `a package changed between the passes leaves the diary and files as they were`() = runTest(dispatcher) {
        unlock()
        opened()
        reader.duringRead = changedAt(3)
        assertEquals(ImportPackage.Result.Failed(ImportPackage.Failure.DAMAGED), import.run())
        assertTrue(store.entries.isEmpty() && files.files.isEmpty())
        assertNull(store.settings[ImportPackage.PENDING_KEY], "reported now")
    }

    @Test
    fun `not enough free space is refused before anything is written, and the import can be retried`() =
        runTest(dispatcher) {
            unlock()
            opened()
            val commitsBefore = transactions.commits
            free = ImportPackage.requiredBytes(pkg.summary) - 1
            val refused = assertIs<ImportPackage.Result.NotEnoughSpace>(import.run())
            assertEquals(ImportPackage.requiredBytes(pkg.summary), refused.neededBytes)
            assertTrue(store.entries.isEmpty() && files.files.isEmpty())
            assertNull(store.settings[ImportPackage.PENDING_KEY], "no marker for an import that never started")
            assertEquals(commitsBefore, transactions.commits, "no transaction")
            free = ImportPackage.requiredBytes(pkg.summary)
            assertIs<ImportPackage.Result.Done>(import.run())
        }

    @Test
    fun `the free space needed covers the images, the text and a safety margin`() {
        val needed = ImportPackage.requiredBytes(pkg.summary)
        assertTrue(needed > pkg.summary.attachmentBytes + pkg.summary.itemBytes + ImportPackage.SAFETY_MARGIN_BYTES - 1)
    }

    @Test
    fun `the package file is deleted only when asked, and a refusal names the file`() = runTest(dispatcher) {
        unlock()
        opened()
        val done = assertIs<ImportPackage.Result.Done>(import.run())
        documents.canDelete = false
        assertEquals(
            ImportPackage.PackageDeletion.NotDeleted("PrivateDiary-20261215-0900.pdpkg"),
            import.deletePackage(done.uri),
        )
        assertTrue(documents.exists(uri))
        documents.canDelete = true
        assertEquals(ImportPackage.PackageDeletion.Deleted, import.deletePackage(done.uri))
        assertFalse(documents.exists(uri))
    }
}
