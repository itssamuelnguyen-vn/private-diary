package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * SPEC 7.3, 7.4 (phase 4b-2, review 4b-2 #1–#6, #9): a manual backup needs the app password typed again; it is written
 * to the document the user picked, then decrypted again in full; on any failure, a lock and a cancellation the
 * document is deleted (a document already gone counts as deleted) and the user is told, by file name, also after the
 * process was killed. A lock stops the work at the next read or write. "Check a backup file" counts tries of the app
 * password like the lock screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ManualBackupTest {
    private val dispatcher = StandardTestDispatcher()
    private val session = SessionManager()
    private val settings = FakeSecureSettings(session)
    private val keyfiles = FakeKeyfiles()
    private val keeper = testKeeper(settings, session, keyfiles, dispatcher)
    private val engine = FakeBackupEngine()
    private val documents = FakeDocuments()
    private val backup = ManualBackup(keeper, engine, documents, settings, keyfiles, session, dispatcher)
    private val uri = "content://test/backup.pdbak"
    private val name = "PrivateDiary-20261206-1200.pdbak"
    private val sealing = FakeKekSealing()

    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    /** Both copies kept and matching the keyfile, as after typing the app password. */
    private suspend fun keepBoth() {
        val salt = checkNotNull(keyfiles.keyfile).pass.salt.copyOf()
        keeper.keepPassNow(PassKekCopy(sealing.validPassKek.copyOf(), salt, KdfParams.ANDROID_LOW))
        keeper.keepRecoveryNow(sealing.validRecoveryKek.copyOf())
    }

    /** The user picked the document: the picker created it, the app claims it. */
    private suspend fun pick() {
        documents.create(uri, name)
        assertEquals(name, backup.claim(uri))
    }

    private fun markerCleared() = settings.values[ManualBackup.PENDING_KEY] == null &&
        settings.values[ManualBackup.PENDING_NAME_KEY] == null

    @Test
    fun `a backup is written, checked in full from the document, and leaves no marker or permission`() =
        runTest(dispatcher) {
            unlock()
            keepBoth()
            pick()
            assertTrue(uri in documents.kept, "a persistable permission is kept while it runs")
            val result = assertIs<ManualBackup.Result.Done>(backup.run(uri, Reauthenticated()))
            assertEquals(3, result.summary.entries)
            assertEquals(1, engine.verifications, "checked once, from the document itself")
            assertContentEquals(sealing.validPassKek, engine.writtenPassKek)
            assertTrue(engine.keysWereWipedAfterUse())
            assertTrue(markerCleared())
            assertFalse(uri in documents.kept, "the permission is given back")
            assertTrue(documents.exists(uri))
            assertTrue(settings.values[BackupKeys.LAST_BACKUP] != null, "the settings page shows it")
        }

    @Test
    fun `every backup needs the app password typed again`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        assertFailsWith<IllegalArgumentException> { backup.run(uri, null) }
        val spent = Reauthenticated().also { it.consume() }
        assertFailsWith<IllegalArgumentException> { backup.run(uri, spent) }
    }

    @Test
    fun `a missing copy deletes the picked document and says what to type`() = runTest(dispatcher) {
        unlock()
        pick()
        val result = assertIs<ManualBackup.Result.NeedsKeys>(backup.run(uri, Reauthenticated()))
        assertEquals(BackupKeks.Missing(needPassword = true, needRecoveryKey = true), result.missing)
        assertTrue(result.deleted)
        assertFalse(result.untouched)
        assertFalse(documents.exists(uri))
        assertTrue(markerCleared())
    }

    /** Review fix-trash-purge-and-picker #1: the save picker returned an existing file the user chose to overwrite. */
    private suspend fun pickExisting(): ByteArray {
        val old = byteArrayOf(7, 7, 7)
        documents.create(uri, name, old)
        backup.claim(uri)
        return old
    }

    @Test
    fun `a manual backup that works clears the automatic backup's wait for content to fix`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        settings.values[BackupKeys.AUTO_ERROR] = "1|CONTENT"
        pick()
        assertIs<ManualBackup.Result.Done>(backup.run(uri, Reauthenticated()))
        assertNull(settings.values[BackupKeys.AUTO_ERROR])
        settings.values[BackupKeys.AUTO_ERROR] = "1|FOLDER"
        pick()
        assertIs<ManualBackup.Result.Done>(backup.run(uri, Reauthenticated()))
        assertEquals("1|FOLDER", settings.values[BackupKeys.AUTO_ERROR], "a folder problem is not fixed by this")
    }

    /** Review 2026-12-17: what refuses the diary is found before the chosen file is opened, and named. */
    @Test
    fun `a diary over the limits leaves a file chosen to overwrite as it was, and says why`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        val old = pickExisting()
        engine.checkError = BackupException.TooLarge("entry count")
        val result = assertIs<ManualBackup.Result.Failed>(backup.run(uri, Reauthenticated()))
        assertTrue(result.untouched)
        assertContentEquals(old, documents.content(uri), "the file was opened before the check")
        assertEquals(BackupProblem.TooLarge, result.problem)
    }

    @Test
    fun `a tag name too long and a damaged photo are named for the user to fix`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        val lookup = object : BackupProblemLookup {
            override suspend fun tagName(tagId: String) = if (tagId == "t1") "tag rất dài" else null

            override suspend fun photoEntry(attachmentId: String) =
                if (attachmentId == "p1") "2026-12-01" to "Đà Lạt" else null
        }
        val named = ManualBackup(keeper, engine, documents, settings, keyfiles, session, dispatcher, problems = lookup)
        suspend fun failed(): ManualBackup.Result.Failed =
            assertIs<ManualBackup.Result.Failed>(named.run(uri, Reauthenticated()))
        engine.checkError = BackupException.TagTooLong("t1")
        pick()
        assertEquals("tag rất dài", assertIs<BackupProblem.LongTag>(failed().problem).name)
        engine.checkError = null
        engine.writeError = BackupException.AttachmentMismatch("p1")
        pick()
        val photo = assertIs<BackupProblem.DamagedPhoto>(failed().problem)
        assertEquals("2026-12-01" to "Đà Lạt", photo.day to photo.title)
        engine.writeError = IOException("test")
        pick()
        assertEquals(BackupProblem.Unknown, failed().problem)
    }

    @Test
    fun `an existing file chosen to overwrite is never deleted before it is written`() = runTest(dispatcher) {
        unlock()
        val old = pickExisting()
        val result = assertIs<ManualBackup.Result.NeedsKeys>(backup.run(uri, Reauthenticated()))
        assertTrue(result.untouched, "not reported as untouched")
        assertContentEquals(old, documents.content(uri), "the user's earlier backup was deleted or changed")
        assertTrue(markerCleared())
        assertFalse(uri in documents.kept, "the permission is given back")
    }

    @Test
    fun `an existing file that cannot be opened for writing is kept as it was`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        val old = pickExisting()
        documents.openError = IOException("test")
        val result = assertIs<ManualBackup.Result.Failed>(backup.run(uri, Reauthenticated()))
        assertTrue(result.untouched, "not reported as untouched")
        assertContentEquals(old, documents.content(uri), "the user's earlier backup was deleted")
        assertTrue(markerCleared())
    }

    @Test
    fun `an existing file that was opened is deleted on a failure, and not called untouched`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pickExisting()
        engine.writeError = IOException("test")
        val result = assertIs<ManualBackup.Result.Failed>(backup.run(uri, Reauthenticated()))
        assertFalse(result.untouched)
        assertFalse(documents.exists(uri))
    }

    @Test
    fun `a process killed right after opening an existing file leaves an empty one, which is deleted`() =
        runTest(dispatcher) {
            unlock()
            pickExisting()
            documents.create(uri, name) // opening it cut off what it held
            val afterRestart = ManualBackup(keeper, engine, documents, settings, keyfiles, session, dispatcher)
            assertEquals(ManualBackup.Interrupted(name, deleted = true), afterRestart.takeInterrupted())
            assertFalse(documents.exists(uri))
        }

    @Test
    fun `killed while opening an existing file in a place that tells no size, the app does not claim to know`() =
        runTest(dispatcher) {
            unlock()
            pickExisting()
            settings.values[ManualBackup.PENDING_OPENING_KEY] = uri
            documents.sizeUnknown = true
            val afterRestart = ManualBackup(keeper, engine, documents, settings, keyfiles, session, dispatcher)
            val expected = ManualBackup.Interrupted(name, deleted = true, untouched = false, unsure = true)
            assertEquals(expected, afterRestart.takeInterrupted())
            assertTrue(documents.exists(uri), "deleted although it may be whole")
        }

    @Test
    fun `a file that was emptied and then could not be opened is not called untouched`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pickExisting()
        documents.onOpen = {
            documents.create(uri, name) // emptied
            throw IOException("test")
        }
        val result = assertIs<ManualBackup.Result.Failed>(backup.run(uri, Reauthenticated()))
        assertFalse(result.untouched)
    }

    @Test
    fun `a backup that still runs is not taken for one that was cut short`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        var taken: ManualBackup.Interrupted? = null
        engine.duringWrite = { launch { taken = backup.takeInterrupted() } } // the screen was opened again
        assertIs<ManualBackup.Result.Done>(backup.run(uri, Reauthenticated()))
        advanceUntilIdle()
        assertNull(taken)
        assertTrue(documents.exists(uri))
    }

    @Test
    fun `a lock while the mark of an opened file goes does not call it untouched at the next unlock`() =
        runTest(dispatcher) {
            unlock()
            keepBoth()
            pickExisting()
            engine.duringWrite = { session.lock() }
            settings.beforeRemove = { if (it == ManualBackup.PENDING_UNTOUCHED_KEY) session.lock() }
            val result = assertIs<ManualBackup.Result.Interrupted>(backup.run(uri, Reauthenticated()))
            assertFalse(result.untouched)
            settings.beforeRemove = {}
            unlock()
            assertEquals(ManualBackup.Interrupted(name, deleted = true), backup.takeInterrupted())
        }

    @Test
    fun `giving up after choosing an existing file keeps it`() = runTest(dispatcher) {
        unlock()
        val old = pickExisting()
        assertTrue(backup.abandon(uri), "nothing unusable is left")
        assertContentEquals(old, documents.content(uri))
    }

    @Test
    fun `a file of unknown size is kept as if it held a backup`() = runTest(dispatcher) {
        unlock()
        documents.sizeUnknown = true
        pick()
        assertTrue(backup.abandon(uri), "nothing unusable is left")
        assertTrue(documents.exists(uri))
    }

    @Test
    fun `after a process death an existing file never written is kept and reported as untouched`() =
        runTest(dispatcher) {
            unlock()
            val old = pickExisting()
            val afterRestart = ManualBackup(keeper, engine, documents, settings, keyfiles, session, dispatcher)
            val expected = ManualBackup.Interrupted(name, deleted = true, untouched = true)
            assertEquals(expected, afterRestart.takeInterrupted())
            assertContentEquals(old, documents.content(uri))
        }

    @Test
    fun `an existing file is deleted once the backup has started writing over it`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pickExisting()
        engine.verifyError = BackupException.Corrupted("test")
        assertEquals(ManualBackup.Result.Failed(name, deleted = true), backup.run(uri, Reauthenticated()))
        assertFalse(documents.exists(uri), "a half-written file was left")
    }

    @Test
    fun `a file that does not verify is deleted and reported by name`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        engine.verifyError = BackupException.Corrupted("test")
        assertEquals(ManualBackup.Result.Failed(name, deleted = true), backup.run(uri, Reauthenticated()))
        assertFalse(documents.exists(uri))
        assertTrue(markerCleared())
    }

    @Test
    fun `a document that cannot be deleted is reported by name for the user to delete`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        engine.writeError = IOException("test: disk full")
        documents.canDelete = false
        assertEquals(ManualBackup.Result.Failed(name, deleted = false), backup.run(uri, Reauthenticated()))
        assertTrue(markerCleared(), "reported now")
    }

    @Test
    fun `a lock during the write stops it at the next write, deletes the document, and the next unlock says so`() =
        runTest(dispatcher) {
            unlock()
            keepBoth()
            pick()
            engine.duringWrite = { session.lock() }
            assertEquals(ManualBackup.Result.Interrupted(name, deleted = true), backup.run(uri, Reauthenticated()))
            assertEquals(0, engine.bytesWrittenAfterHook, "nothing written after the lock")
            assertFalse(documents.exists(uri))
            assertEquals(uri, settings.values[ManualBackup.PENDING_KEY], "the marker cannot be cleared while locked")
            unlock()
            // Review 4b-2 #1: the document is already gone; that counts as deleted, not "delete it yourself".
            assertEquals(ManualBackup.Interrupted(name, deleted = true), backup.takeInterrupted())
            assertTrue(markerCleared())
            assertNull(backup.takeInterrupted(), "reported once")
        }

    @Test
    fun `a lock during the check stops it at the next read`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        engine.duringVerify = { session.lock() }
        assertIs<ManualBackup.Result.Interrupted>(backup.run(uri, Reauthenticated()))
        assertEquals(0, engine.bytesReadAfterHook, "nothing read after the lock")
        assertFalse(documents.exists(uri))
    }

    @Test
    fun `a lock after the backup is checked keeps the document and reports it done`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        settings.beforePut = { if (it == BackupKeys.LAST_BACKUP) session.lock() }
        assertIs<ManualBackup.Result.Done>(backup.run(uri, Reauthenticated()))
        assertTrue(documents.exists(uri), "checked in full: never deleted by the bookkeeping")
        assertTrue(markerCleared(), "the next unlock does not report it as interrupted")
        assertNull(settings.values[BackupKeys.LAST_BACKUP])
    }

    @Test
    fun `leaving the screen cancels the backup, deletes the document and clears the marker`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        val job = async { backup.run(uri, Reauthenticated()) }
        engine.duringWrite = { job.cancel() }
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertFailsWith<CancellationException> { job.await() }
        assertEquals(0, engine.bytesWrittenAfterHook)
        assertFalse(documents.exists(uri))
        assertTrue(markerCleared())
    }

    @Test
    fun `a backup cut short by the process dying is reported by name and its document deleted`() = runTest(dispatcher) {
        unlock()
        pick()
        assertTrue(backup.hasInterrupted())
        assertEquals(ManualBackup.Interrupted(name, deleted = true), backup.takeInterrupted())
        assertFalse(documents.exists(uri))
        assertFalse(uri in documents.kept)
        assertTrue(markerCleared())
    }

    @Test
    fun `an interrupted backup whose document cannot be deleted is reported once, by name`() = runTest(dispatcher) {
        unlock()
        pick()
        documents.canDelete = false
        assertEquals(ManualBackup.Interrupted(name, deleted = false), backup.takeInterrupted())
        assertTrue(markerCleared())
    }

    @Test
    fun `giving up after picking deletes the document, and an old marker never touches a newer one`() =
        runTest(dispatcher) {
            unlock()
            pick()
            backup.abandon(uri)
            assertFalse(documents.exists(uri))
            assertTrue(markerCleared())
            // Review 4b-2 #9: a newer backup's marker is not dropped by the end of an older one.
            val newer = "content://test/newer.pdbak"
            documents.create(newer, "newer.pdbak")
            backup.claim(newer)
            backup.abandon(uri)
            assertEquals(newer, settings.values[ManualBackup.PENDING_KEY])
        }

    @Test
    fun `a separate backup password wraps the backup, the recovery key too, and its key is wiped`() =
        runTest(dispatcher) {
            unlock()
            keepBoth()
            pick()
            val result = Password.fromChars("mật khẩu riêng " + "x".repeat(8)).use {
                backup.run(uri, Reauthenticated(), it)
            }
            assertIs<ManualBackup.Result.Done>(result)
            assertContentEquals(engine.separateKek, engine.writtenPassKek)
            assertContentEquals(sealing.validRecoveryKek, engine.writtenRecoveryKek)
            assertEquals(KdfParams.ANDROID_LOW, engine.separateParams, "the device's own Argon2id parameters")
            assertTrue(engine.separateCopyClosed(), "the separate password's KEK is wiped")
        }

    @Test
    fun `a cancellation while the separate password's KEK is derived still wipes it`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        pick()
        val job = async { Password.fromChars("x".repeat(12)).use { backup.run(uri, Reauthenticated(), it) } }
        engine.duringPassKek = { job.cancel() }
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertTrue(engine.separateCopyClosed())
        assertFalse(documents.exists(uri))
    }

    @Test
    fun `the recovery key typed once is kept only if it opens this keyfile`() = runTest(dispatcher) {
        unlock()
        val key = RecoveryKey.generate(FixtureSodium)
        sealing.recoveryKeyOpens = false
        val keeper2 = testKeeper(settings, session, keyfiles, dispatcher, sealing)
        assertFalse(keeper2.keepRecoveryFrom(key))
        assertNull(settings.values[KekCopyKeeper.RECOVERY_KEY])
        sealing.recoveryKeyOpens = true
        assertTrue(keeper2.keepRecoveryFrom(key))
        assertTrue(KekCopyKeeper.RECOVERY_KEY in settings.values)
    }

    private fun verify(attempts: FailedAttempts) =
        VerifyBackup(engine, documents, keyfiles, PasswordGate(attempts, dispatcher), dispatcher)

    @Test
    fun `checking a file reports wrong credentials, damage and newer versions apart`() = runTest(dispatcher) {
        unlock()
        val check = verify(FailedAttempts(InMemoryAttemptStore(), FakeClock()))
        documents.create(uri, name)
        val secret = BackupSecret.WithPassword(Password.fromChars("x".repeat(12)))
        assertIs<VerifyBackup.Result.Ok>(check.check(uri, secret))
        engine.verifyError = BackupException.WrongPassword()
        assertEquals(VerifyBackup.Result.WrongSecret, check.check(uri, secret))
        engine.verifyError = BackupException.NewerVersion(2)
        assertEquals(VerifyBackup.Result.NewerVersion, check.check(uri, secret))
        engine.verifyError = BackupException.Corrupted("test")
        assertEquals(VerifyBackup.Result.Damaged, check.check(uri, secret))
        engine.verifyError = null
        documents.unreadable = true
        assertEquals(VerifyBackup.Result.Unreadable, check.check(uri, secret))
    }

    @Test
    fun `password tries on a file wrapped with the app password count like the lock screen`() = runTest(dispatcher) {
        // Review 4b-2 #6: the file carries the keyfile's salt, so a try is a try of the app password.
        unlock()
        val store = InMemoryAttemptStore()
        val check = verify(FailedAttempts(store, FakeClock()))
        documents.create(uri, name)
        engine.salt = checkNotNull(keyfiles.keyfile).pass.salt.copyOf()
        engine.verifyError = BackupException.WrongPassword()
        val secret = BackupSecret.WithPassword(Password.fromChars("x".repeat(12)))
        repeat(4) { assertEquals(VerifyBackup.Result.WrongSecret, check.check(uri, secret)) }
        assertEquals(4, store.stored.failures)
        assertIs<VerifyBackup.Result.LockedOut>(check.check(uri, secret), "the fifth starts the lockout")
        engine.verifyError = null
        assertIs<VerifyBackup.Result.LockedOut>(check.check(uri, secret), "refused during the lockout")
    }

    @Test
    fun `tries on other files and recovery keys are not counted`() = runTest(dispatcher) {
        unlock()
        val store = InMemoryAttemptStore()
        val check = verify(FailedAttempts(store, FakeClock()))
        documents.create(uri, name)
        engine.salt = ByteArray(16) { 7 }
        engine.verifyError = BackupException.WrongPassword()
        repeat(6) { check.check(uri, BackupSecret.WithPassword(Password.fromChars("x".repeat(12)))) }
        assertEquals(0, store.stored.failures)
    }
}

/** Records what a backup was written with; "writes" and "verifies" a few bytes (no libsodium on the JVM). */
internal class FakeBackupEngine : BackupEngine {
    var writtenPassKek: ByteArray? = null
    var writtenRecoveryKek: ByteArray? = null
    private var passArray: ByteArray? = null
    private var recoveryArray: ByteArray? = null
    var verifications = 0
    var writeError: Exception? = null
    var verifyError: Exception? = null
    var checkError: Exception? = null
    var duringWrite: () -> Unit = {}
    var duringVerify: () -> Unit = {}
    var duringPassKek: () -> Unit = {}
    var bytesWrittenAfterHook = 0
    var bytesReadAfterHook = 0
    val separateKek = ByteArray(32) { 8 }
    var separateParams: KdfParams? = null
    private var separateCopy: PassKekCopy? = null
    var salt = ByteArray(16) { 1 }

    override fun write(out: OutputStream, keys: BackupWrapKeys) {
        val k = keys as BackupWrapKeys.FromKeks
        writtenPassKek = k.passKek.copyOf()
        writtenRecoveryKek = k.recoveryKek.copyOf()
        passArray = k.passKek
        recoveryArray = k.recoveryKek
        out.write("PD".encodeToByteArray())
        duringWrite()
        writeError?.let { throw it }
        out.write("BK".encodeToByteArray())
        bytesWrittenAfterHook += 2
    }

    override fun check() {
        checkError?.let { throw it }
    }

    override fun verify(input: InputStream, secret: BackupSecret): BackupSummary {
        verifications++
        verifyError?.let { throw it }
        input.read(ByteArray(2))
        duringVerify()
        bytesReadAfterHook += input.read(ByteArray(2)).coerceAtLeast(0)
        return BackupSummary(3, 1, 1, 0, "2026-01-01", "2026-12-06", 0L)
    }

    override fun passKekFor(password: Password, params: KdfParams): PassKekCopy {
        separateParams = params
        return PassKekCopy(separateKek.copyOf(), ByteArray(16) { 1 }, params).also {
            separateCopy = it
            duringPassKek()
        }
    }

    override fun passwordSalt(input: InputStream): ByteArray = salt.copyOf()

    /** The key arrays handed to [write] were wiped once the backup was done. */
    fun keysWereWipedAfterUse() =
        checkNotNull(passArray).all { it == 0.toByte() } && checkNotNull(recoveryArray).all { it == 0.toByte() }

    fun separateCopyClosed() = runCatching { checkNotNull(separateCopy).kek }.isFailure
}

/** Behaves like a Storage Access Framework provider: deleting a document that is gone throws "not found" (GONE). */
internal class FakeDocuments : BackupDocuments {
    private val docs = mutableMapOf<String, ByteArrayOutputStream>()
    private val names = mutableMapOf<String, String>()
    val kept = mutableSetOf<String>()
    var canDelete = true
    var unreadable = false

    /** The provider does not report sizes. */
    var sizeUnknown = false

    /** [content] non-empty: an existing file the user chose to overwrite in the save picker. */
    fun create(uri: String, name: String, content: ByteArray = ByteArray(0)) {
        docs[uri] = ByteArrayOutputStream().apply { write(content) }
        names[uri] = name
    }

    fun exists(uri: String) = uri in docs

    fun content(uri: String): ByteArray? = docs[uri]?.toByteArray()

    override fun size(uri: String): Long? = if (sizeUnknown) null else docs[uri]?.size()?.toLong()

    /** Opening for writing fails, before anything is cut off. */
    var openError: IOException? = null
    var onOpen: () -> Unit = {}

    override fun openOutput(uri: String): OutputStream {
        openError?.let { throw it }
        onOpen()
        return docs[uri]?.also { it.reset() } ?: throw IOException("gone")
    }

    override fun openInput(uri: String): InputStream {
        if (unreadable) throw IOException("test: unreadable")
        return ByteArrayInputStream(docs[uri]?.toByteArray() ?: throw IOException("gone"))
    }

    /** The card or USB stick was taken out: Android says "not found", and the file is still on it. */
    var unplugged = false

    /** Runs while the provider deletes. */
    var onDelete: () -> Unit = {}

    override fun delete(uri: String): DeleteResult = when {
        unplugged || uri !in docs.also { onDelete() } -> DeleteResult.GONE
        !canDelete -> DeleteResult.FAILED
        else -> DeleteResult.DELETED.also { docs.remove(uri) }
    }

    override fun keep(uri: String) {
        kept += uri
    }

    override fun release(uri: String) {
        kept -= uri
    }

    override fun displayName(uri: String): String? = names[uri]
}
