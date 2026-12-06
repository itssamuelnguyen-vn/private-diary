package app.privatediary.domain

import app.privatediary.security.SessionLockedException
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * SPEC 7.3, 7.4 (phase 4b-2): a manual backup is written to the document the user picked, then decrypted again in
 * full with the kept KEKs; on any failure, and when the app locks, the half-written document is deleted and the user
 * is told, also after the process was killed (a marker in settings_secure, never content). A separate backup password
 * needs the app password typed again first (counted, SPEC 4.2).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ManualBackupTest {
    private val dispatcher = StandardTestDispatcher()
    private val session = SessionManager()
    private val settings = FakeSecureSettings()
    private val keyfiles = FakeKeyfiles()
    private val keeper = testKeeper(settings, session, keyfiles, dispatcher)
    private val engine = FakeBackupEngine()
    private val documents = FakeDocuments()
    private val backup = ManualBackup(keeper, engine, documents, settings, keyfiles, dispatcher)
    private val uri = "content://test/backup.pdbak"
    private val sealing = FakeKekSealing()

    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    /** Both copies kept and matching the keyfile, as after onboarding. */
    private suspend fun keepBoth() {
        val salt = checkNotNull(keyfiles.keyfile).pass.salt.copyOf()
        keeper.keepPassNow(PassKekCopy(sealing.validPassKek.copyOf(), salt, KdfParams.ANDROID_LOW))
        keeper.keepRecoveryNow(sealing.validRecoveryKek.copyOf())
    }

    @Test
    fun `a backup is written with the kept KEKs, checked in full, and leaves no marker`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        assertNull(backup.keysNeeded())
        documents.create(uri)
        val result = assertIs<ManualBackup.Result.Done>(backup.run(uri))
        assertEquals(3, result.summary.entries)
        assertEquals(1, engine.verifications, "checked once, from the document itself")
        assertContentEquals(sealing.validPassKek, engine.writtenPassKek)
        assertContentEquals(sealing.validRecoveryKek, engine.writtenRecoveryKek)
        assertTrue(engine.keysWereWipedAfterUse())
        assertFalse(documents.deleted.contains(uri))
        assertNull(settings.values[ManualBackup.PENDING_KEY])
    }

    @Test
    fun `missing copies are asked for before a document is picked`() = runTest(dispatcher) {
        unlock()
        assertEquals(BackupKeks.Missing(needPassword = true, needRecoveryKey = true), backup.keysNeeded())
        documents.create(uri)
        assertIs<ManualBackup.Result.NeedsKeys>(backup.run(uri))
        assertTrue(uri in documents.deleted, "the empty document the picker created is removed")
    }

    @Test
    fun `a file that does not verify is deleted and reported`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        documents.create(uri)
        engine.verifyError = BackupException.Corrupted("test")
        assertEquals(ManualBackup.Result.Failed(deleted = true), backup.run(uri))
        assertTrue(uri in documents.deleted)
        assertNull(settings.values[ManualBackup.PENDING_KEY])
    }

    @Test
    fun `a write error deletes the document and is reported, also when it cannot be deleted`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        documents.create(uri)
        engine.writeError = IOException("test: disk full")
        documents.canDelete = false
        assertEquals(ManualBackup.Result.Failed(deleted = false), backup.run(uri))
        assertTrue(uri in documents.deleted, "a delete was tried")
    }

    @Test
    fun `a lock during the backup deletes the document, and the next unlock reports it`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        documents.create(uri)
        // The lock closes the database: the source's next read throws, as RoomBackupSource does.
        engine.duringWrite = {
            session.lock()
            throw SessionLockedException()
        }
        assertEquals(ManualBackup.Result.Interrupted, backup.run(uri))
        assertTrue(uri in documents.deleted)
        assertEquals(uri, settings.values[ManualBackup.PENDING_KEY], "the marker could not be cleared while locked")
        unlock()
        assertEquals(ManualBackup.Interrupted(deleted = true), backup.takeInterrupted())
        assertNull(settings.values[ManualBackup.PENDING_KEY])
        assertNull(backup.takeInterrupted(), "reported once")
    }

    @Test
    fun `a backup cut short by the process dying is found and its document deleted at the next unlock`() =
        runTest(dispatcher) {
            unlock()
            settings.values[ManualBackup.PENDING_KEY] = uri
            documents.create(uri)
            assertEquals(ManualBackup.Interrupted(deleted = true), backup.takeInterrupted())
            assertTrue(uri in documents.deleted)
        }

    @Test
    fun `a document picked and then given up is deleted, and the marker covers the time in between`() =
        runTest(dispatcher) {
            unlock()
            documents.create(uri)
            backup.claim(uri)
            assertEquals(uri, settings.values[ManualBackup.PENDING_KEY], "a kill now is reported at the next unlock")
            backup.abandon(uri)
            assertTrue(uri in documents.deleted)
            assertNull(settings.values[ManualBackup.PENDING_KEY])
        }

    @Test
    fun `a separate backup password needs the app password typed again, once`() = runTest(dispatcher) {
        unlock()
        keepBoth()
        documents.create(uri)
        val proof = Reauthenticated()
        val result = Password.fromChars("mật khẩu riêng " + "x".repeat(8)).use { backup.run(uri, it, proof) }
        assertIs<ManualBackup.Result.Done>(result)
        assertFalse(proof.isUnused, "the proof is spent")
        assertContentEquals(engine.separateKek, engine.writtenPassKek, "wrapped with the separate password's KEK")
        assertContentEquals(sealing.validRecoveryKek, engine.writtenRecoveryKek, "the recovery key still opens it")
        assertEquals(KdfParams.ANDROID_LOW, engine.separateParams, "the device's own Argon2id parameters")
        documents.create(uri)
        assertFailsWith<IllegalArgumentException>("a spent proof") {
            Password.fromChars("x".repeat(12)).use { backup.run(uri, it, proof) }
        }
    }

    @Test
    fun `the recovery key typed once is kept only if it opens this keyfile`() = runTest(dispatcher) {
        unlock()
        val key = RecoveryKey.generate(FixtureSodium)
        sealing.recoveryKeyOpens = false
        val wrong = testKeeper(settings, session, keyfiles, dispatcher, sealing)
        assertFalse(wrong.keepRecoveryFrom(key))
        assertNull(settings.values[KekCopyKeeper.RECOVERY_KEY])
        sealing.recoveryKeyOpens = true
        assertTrue(wrong.keepRecoveryFrom(key))
        advanceUntilIdle()
        assertTrue(KekCopyKeeper.RECOVERY_KEY in settings.values)
    }

    @Test
    fun `checking a file reports wrong credentials, damage and newer versions apart`() = runTest(dispatcher) {
        unlock()
        val verify = VerifyBackup(engine, documents, dispatcher)
        documents.create(uri)
        val secret = BackupSecret.WithPassword(Password.fromChars("x".repeat(12)))
        assertIs<VerifyBackup.Result.Ok>(verify.check(uri, secret))
        engine.verifyError = BackupException.WrongPassword()
        assertEquals(VerifyBackup.Result.WrongSecret, verify.check(uri, secret))
        engine.verifyError = BackupException.WrongRecoveryKey()
        assertEquals(VerifyBackup.Result.WrongSecret, verify.check(uri, secret))
        engine.verifyError = BackupException.NewerVersion(2)
        assertEquals(VerifyBackup.Result.NewerVersion, verify.check(uri, secret))
        engine.verifyError = BackupException.Corrupted("test")
        assertEquals(VerifyBackup.Result.Damaged, verify.check(uri, secret))
        engine.verifyError = null
        documents.unreadable = true
        assertEquals(VerifyBackup.Result.Unreadable, verify.check(uri, secret))
    }
}

/** Records what a backup was written with; "writes" a few bytes; "verifies" them back (no libsodium on the JVM). */
internal class FakeBackupEngine : BackupEngine {
    var writtenPassKek: ByteArray? = null
    var writtenRecoveryKek: ByteArray? = null
    private var passArray: ByteArray? = null
    private var recoveryArray: ByteArray? = null
    var verifications = 0
    var writeError: Exception? = null
    var verifyError: Exception? = null
    var duringWrite: () -> Unit = {}
    val separateKek = ByteArray(32) { 8 }
    var separateParams: KdfParams? = null

    override fun write(out: OutputStream, keys: BackupWrapKeys) {
        val k = keys as BackupWrapKeys.FromKeks
        writtenPassKek = k.passKek.copyOf()
        writtenRecoveryKek = k.recoveryKek.copyOf()
        passArray = k.passKek
        recoveryArray = k.recoveryKek
        duringWrite()
        writeError?.let { throw it }
        out.write("PDBK".encodeToByteArray())
    }

    override fun verify(input: InputStream, secret: BackupSecret): BackupSummary {
        verifications++
        verifyError?.let { throw it }
        val written = input.readBytes().decodeToString() == "PDBK"
        check(written || secret !is BackupSecret.WithKeks) { "not what was written" }
        return BackupSummary(3, 1, 1, 0, "2026-01-01", "2026-12-06", 0L)
    }

    override fun passKekFor(password: Password, params: KdfParams): PassKekCopy {
        separateParams = params
        return PassKekCopy(separateKek.copyOf(), ByteArray(16) { 1 }, params)
    }

    /** The key arrays handed to [write] were wiped once the backup was done. */
    fun keysWereWipedAfterUse() =
        checkNotNull(passArray).all { it == 0.toByte() } && checkNotNull(recoveryArray).all { it == 0.toByte() }
}

internal class FakeDocuments : BackupDocuments {
    private val docs = mutableMapOf<String, ByteArrayOutputStream>()
    val deleted = mutableListOf<String>()
    var canDelete = true
    var unreadable = false

    fun create(uri: String) {
        docs[uri] = ByteArrayOutputStream()
    }

    override fun openOutput(uri: String): OutputStream = checkNotNull(docs[uri]).also { it.reset() }

    override fun openInput(uri: String): InputStream {
        if (unreadable) throw IOException("test: unreadable")
        return ByteArrayInputStream(checkNotNull(docs[uri]).toByteArray())
    }

    override fun delete(uri: String): Boolean {
        deleted += uri
        if (canDelete) docs.remove(uri)
        return canDelete
    }
}
