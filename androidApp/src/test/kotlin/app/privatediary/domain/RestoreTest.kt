package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupSettings
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * SPEC 7.5 (phase 4b-3): the whole file is checked before anything is touched; the restore then runs in ONE
 * transaction. A marker in settings_secure is committed first and removed inside that transaction, so a restore cut
 * short (lock, kill) is reported at the next unlock with the diary unchanged. Image files written by a restore that
 * did not commit are deleted; files it replaced only after the commit. Tries of the app password count (SPEC 4.2).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoreTest {
    private val dispatcher = StandardTestDispatcher()
    private val session = SessionManager()
    private val store = FakeRestoreStore()
    private val transactions = FakeRestoreTransactions(store, session)
    private val files = FakeAttachmentStore()
    private val documents = FakeDocuments()
    private val keyfiles = FakeKeyfiles()
    private val attempts = InMemoryAttemptStore()
    private val backup = FakeBackup(
        entries = listOf(entry("e1", att = listOf("a1")), entry("e2")),
        images = mapOf(image("a1", "e1") to byteArrayOf(1, 2, 3)),
    )
    private val reader = FakeRestoreReader(backup)
    private val shown = mutableListOf<Map<String, String>>()
    private var onShow: () -> Unit = {}
    private val restore = Restore(
        reader,
        documents,
        transactions,
        files,
        StoreSettings(store, session),
        BackupPasswordTries(documents, keyfiles, gate(), dispatcher),
        session,
        dispatcher,
        showSettings = {
            assertEquals(1, transactions.commits, "applied before the commit")
            shown += it
            onShow()
        },
    )
    private val uri = "content://test/old.pdbak"

    private fun gate() = PasswordGate(FailedAttempts(attempts, FakeClock()), dispatcher)

    // TEST FIXTURE ONLY — not a real secret
    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    // TEST FIXTURE ONLY — not a real secret
    private fun password() = BackupSecret.WithPassword(Password.fromChars("x".repeat(12)))

    /** The diary before the restore: one entry with an image file. */
    private fun localDiary() {
        store.insertEntry(entry("local"))
        store.insertAttachment(image("a-local", "local"), "local-file", ByteArray(32))
        files.files["local-file"] = listOf(9)
    }

    private suspend fun opened(): Restore.OpenResult.Ready {
        documents.create(uri, "old.pdbak")
        return assertIs<Restore.OpenResult.Ready>(restore.open(uri, password()))
    }

    @Test
    fun `a checked backup is merged in one transaction and the marker goes with it`() = runTest(dispatcher) {
        unlock()
        localDiary()
        val ready = opened()
        assertEquals(2, ready.summary.entries)
        assertFalse(ready.diaryEmpty)
        var markerDuringRead: String? = null
        reader.duringRead = { if (it == 0) markerDuringRead = store.settings[Restore.PENDING_KEY] }
        val done = assertIs<Restore.Result.Done>(restore.run(RestoreMode.MERGE))
        assertEquals(2, done.report.added)
        assertTrue(markerDuringRead != null, "the marker is committed before the restore starts")
        assertNull(store.settings[Restore.PENDING_KEY], "and removed with the restore")
        assertEquals(setOf("local", "e1", "e2"), store.entries.keys)
        assertEquals(1, transactions.commits)
        assertTrue(reader.opened.single().closed, "the backup key is wiped")
    }

    @Test
    fun `a lock during the first pass stops the check at the next read`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "old.pdbak")
        reader.duringOpen = { session.lock() }
        assertFailsWith<SessionLockedException> { restore.open(uri, password()) }
        assertEquals(0, reader.readsAfterOpenHook, "nothing decrypted after the lock")
        unlock()
        assertEquals(Restore.Result.NotOpened, restore.run(RestoreMode.MERGE), "no backup key kept")
    }

    @Test
    fun `replace deletes the old image files only after the commit`() = runTest(dispatcher) {
        unlock()
        localDiary()
        opened()
        assertIs<Restore.Result.Done>(restore.run(RestoreMode.REPLACE))
        assertEquals(setOf("e1", "e2"), store.entries.keys)
        assertFalse("local-file" in files.files)
        assertEquals(1, files.files.size)
    }

    private fun withSettings() {
        val settings = BackupSettings(mapOf("theme" to "dark", "mood_enabled" to "false"))
        reader.backup = FakeBackup(settings = settings, entries = listOf(entry("e1"), entry("e2")))
    }

    @Test
    fun `replace applies the theme and the language after the commit`() = runTest(dispatcher) {
        unlock()
        withSettings()
        opened()
        val done = assertIs<Restore.Result.Done>(restore.run(RestoreMode.REPLACE))
        assertEquals(2, done.report.settingsApplied)
        assertEquals(listOf(mapOf("theme" to "dark")), shown)
        assertEquals("false", store.settings["mood_enabled"])
    }

    @Test
    fun `merge leaves the settings of this phone alone`() = runTest(dispatcher) {
        unlock()
        withSettings()
        opened()
        assertIs<Restore.Result.Done>(restore.run(RestoreMode.MERGE))
        assertEquals(emptyList(), shown)
        assertNull(store.settings["mood_enabled"])
    }

    @Test
    fun `a theme that cannot be set does not undo or hide a finished restore`() = runTest(dispatcher) {
        unlock()
        withSettings()
        opened()
        onShow = { throw IOException("test") }
        assertIs<Restore.Result.Done>(restore.run(RestoreMode.REPLACE))
        assertEquals(setOf("e1", "e2"), store.entries.keys)
    }

    @Test
    fun `a restore that did not commit changes no setting`() = runTest(dispatcher) {
        unlock()
        withSettings()
        opened()
        reader.duringRead = corruptAt(3) // steps: begin, settings, e1, e2
        assertIs<Restore.Result.Failed>(restore.run(RestoreMode.REPLACE))
        assertNull(store.settings["mood_enabled"])
        assertEquals(emptyList(), shown)
    }

    @Test
    fun `a file damaged half-way leaves the diary and its files as they were`() = runTest(dispatcher) {
        unlock()
        localDiary()
        opened()
        reader.duringRead = corruptAt(5) // steps: begin, settings, e1, e2, image of e1, commit
        assertEquals(Restore.Result.Failed(Restore.Failure.DAMAGED), restore.run(RestoreMode.REPLACE))
        assertEquals(setOf("local"), store.entries.keys, "rolled back")
        assertEquals(setOf("local-file"), files.files.keys, "new files deleted, old ones kept")
        assertNull(store.settings[Restore.PENDING_KEY], "reported now")
    }

    @Test
    fun `a lock half-way rolls back, deletes the new files, and the next unlock says the diary is unchanged`() =
        runTest(dispatcher) {
            unlock()
            localDiary()
            opened()
            reader.duringRead = { if (it == 5) session.lock() } // after the image file was written
            assertEquals(Restore.Result.Interrupted, restore.run(RestoreMode.REPLACE))
            assertEquals(setOf("local"), store.entries.keys)
            assertEquals(setOf("local-file"), files.files.keys)
            assertTrue(Restore.PENDING_KEY in store.settings, "cannot be cleared while locked")
            unlock()
            assertTrue(restore.takeInterrupted())
            assertFalse(restore.takeInterrupted(), "reported once")
        }

    @Test
    fun `leaving the screen cancels the restore and rolls it back`() = runTest(dispatcher) {
        unlock()
        localDiary()
        opened()
        val job = async { restore.run(RestoreMode.REPLACE) }
        reader.duringRead = { if (it == 5) job.cancel() }
        advanceUntilIdle()
        assertFailsWith<CancellationException> { job.await() }
        assertEquals(setOf("local"), store.entries.keys)
        assertEquals(setOf("local-file"), files.files.keys)
        assertNull(store.settings[Restore.PENDING_KEY])
    }

    @Test
    fun `a lock before the restore starts wipes the checked backup's key`() = runTest(dispatcher) {
        unlock()
        opened()
        session.lock()
        assertTrue(reader.opened.single().closed)
        unlock()
        assertEquals(Restore.Result.NotOpened, restore.run(RestoreMode.MERGE))
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `giving up after the check wipes the key`() = runTest(dispatcher) {
        unlock()
        opened()
        restore.discard()
        assertTrue(reader.opened.single().closed)
        assertEquals(Restore.Result.NotOpened, restore.run(RestoreMode.MERGE))
    }

    @Test
    fun `an empty diary is reported so no merge or replace has to be chosen`() = runTest(dispatcher) {
        unlock()
        assertTrue(opened().diaryEmpty)
    }

    @Test
    fun `wrong secrets, damaged and unreadable files are reported apart`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "old.pdbak")
        reader.openError = BackupException.WrongRecoveryKey()
        assertEquals(Restore.OpenResult.WrongSecret, restore.open(uri, password()))
        reader.openError = BackupException.NewerVersion(2)
        assertEquals(Restore.OpenResult.NewerVersion, restore.open(uri, password()))
        reader.openError = BackupException.Corrupted("test")
        assertEquals(Restore.OpenResult.Damaged, restore.open(uri, password()))
        reader.openError = null
        documents.unreadable = true
        assertEquals(Restore.OpenResult.Unreadable, restore.open(uri, password()))
    }

    @Test
    fun `password tries on a backup of the current app password count like the lock screen`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "old.pdbak")
        reader.salt = checkNotNull(keyfiles.keyfile).pass.salt.copyOf()
        reader.openError = BackupException.WrongPassword()
        repeat(4) { assertEquals(Restore.OpenResult.WrongSecret, restore.open(uri, password())) }
        assertEquals(4, attempts.stored.failures)
        assertIs<Restore.OpenResult.LockedOut>(restore.open(uri, password()))
    }

    @Test
    fun `tries on other backups are not counted`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, "old.pdbak")
        reader.salt = ByteArray(16) { 5 }
        reader.openError = BackupException.WrongPassword()
        repeat(6) { restore.open(uri, password()) }
        assertEquals(0, attempts.stored.failures)
    }

    @Test
    fun `an error reading the file rolls back and is reported`() = runTest(dispatcher) {
        unlock()
        localDiary()
        opened()
        reader.duringRead = { if (it == 3) throw IOException("test: disk full") }
        assertEquals(Restore.Result.Failed(Restore.Failure.UNREADABLE), restore.run(RestoreMode.MERGE))
        assertEquals(setOf("local"), store.entries.keys)
    }

    @Test
    fun `replace needs the words THAY THẾ typed`() {
        assertTrue(Restore.isReplaceConfirmation("THAY THẾ"))
        assertTrue(Restore.isReplaceConfirmation(" thay  thế "))
        assertTrue(Restore.isReplaceConfirmation("THAY THE\u0302\u0301"), "decomposed, as some keyboards send it")
        assertFalse(Restore.isReplaceConfirmation("THAY THE"))
        assertFalse(Restore.isReplaceConfirmation("THAY"))
        assertFalse(Restore.isReplaceConfirmation(""))
    }
}
