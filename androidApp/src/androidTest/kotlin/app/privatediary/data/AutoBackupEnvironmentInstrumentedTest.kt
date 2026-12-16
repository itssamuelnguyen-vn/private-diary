package app.privatediary.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidAutoBackupEnvironments
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.Sodium
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 4b-4 on the phone (SPEC 7.3): after the app's session locked, the automatic backup opens the same SQLCipher
 * file with the temporary DEK in its own session, writes a backup that its keys open, and closing (or expiring) that
 * session closes the database and wipes the DEK.
 */
@RunWith(AndroidJUnit4::class)
class AutoBackupEnvironmentInstrumentedTest {
    private val fileName = "test-auto-" + Uuid7.generate() + ".db"
    private val sodium = Sodium.primitives
    private val attDir = File(TestApp.context.cacheDir, "test-att-" + Uuid7.generate())
    private val session = SessionManager()
    private lateinit var holder: DatabaseHolder
    private val dek = sodium.randomBytes(32)

    // TEST FIXTURE ONLY — random keys of this test, not real secrets
    private val passKek = sodium.randomBytes(32)
    private val salt = sodium.randomBytes(16)
    private val recoveryKek = sodium.randomBytes(32)

    private fun environments() =
        AndroidAutoBackupEnvironments(
            TestApp.context, TestApp.get(), attDir, "test", FakeDisplayOutside(), fileName = fileName,
        )

    @Before
    fun setUp() {
        attDir.mkdirs()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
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

    @Test
    fun theLockedDiaryIsBackedUpWithTheTemporaryDekWhichIsWipedOnClose() = runBlocking<Unit> {
        EntryRepository(holder).create(title = "t", body = "b")
        session.lock()
        check(session.awaitCleanup(5_000))
        val temporary = dek.copyOf()
        val env = environments().open(temporary)
        val file = ByteArrayOutputStream().also {
            env.engine.write(it, BackupWrapKeys.FromKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek))
        }.toByteArray()
        val summary = env.engine.verify(
            ByteArrayInputStream(file),
            BackupSecret.WithKeks(passKek, salt, TestApp.FAST_KDF, recoveryKek),
        )
        assertEquals(1, summary.entries)
        env.close()
        assertTrue(temporary.all { it == 0.toByte() }, "closing wipes the temporary DEK")
        assertFailsWith<SessionLockedException> { env.checkOpen() }
    }

    @Test
    fun expiringStopsTheEnvironmentAtOnce() = runBlocking<Unit> {
        session.lock()
        check(session.awaitCleanup(5_000))
        val env = environments().open(dek.copyOf())
        env.expire()
        assertFailsWith<SessionLockedException> { env.checkOpen() }
        assertFailsWith<SessionLockedException> { env.settings.get("anything") }
        env.close()
    }
}
