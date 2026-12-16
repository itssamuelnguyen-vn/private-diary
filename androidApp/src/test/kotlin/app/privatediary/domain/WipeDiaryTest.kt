package app.privatediary.domain

import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * SPEC 4.1, 4.15 "delete all data": refused as long as the keyfile is there, finished whatever happens once it is not,
 * and cut short at every step without ever deleting a diary that can still be opened.
 */
class WipeDiaryTest {
    private val dir: File = Files.createTempDirectory("wipe").toFile()
    private val attachments = File(dir, "att")
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles()
    private val database = FakeDatabaseFile().apply { present = true }
    private val bio = FakeBiometricKeys()
    private var marker = WipeMarker(dir)
    private val autosave = AutosaveRegistry()

    /** A crash: the process is gone, nothing after it runs, not even a catch. */
    private class Killed : Error("process killed")

    /** Runs right before the keyfile goes. */
    private var duringDelete: () -> Unit = {}
    private var killAt: String? = null
    private val steps = mutableListOf<String>()

    private fun step(name: String) {
        steps += name
        if (killAt == name) throw Killed()
    }

    private val outside = object : OutsideData {
        var error: Exception? = null
        var cacheDrops = 0
        override fun dropCache() {
            cacheDrops++
        }

        override suspend fun stopWork() = step("stopWork")
        override suspend fun clear() {
            step("clear")
            error?.let { throw it }
        }
    }

    /** The app's objects after a new start of the process; the files and the fakes of them stay. */
    private fun app(): WipeDiary {
        val keys = object : KeyfileGateway by keyfiles {
            override fun delete() {
                step("beforeKeyfile")
                duringDelete()
                keyfiles.delete()
                step("afterKeyfile")
            }
        }
        val db = object : DiaryDatabaseFile by database {
            override fun delete() {
                step("database")
                database.delete()
            }
        }
        val scope = CoroutineScope(Dispatchers.Unconfined + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> })
        return WipeDiary(session, keys, startup(db), autosave, marker, outside, scope)
    }

    private fun startup(db: DiaryDatabaseFile = database) = StartupCheck(keyfiles, db, attachments, bio, marker)

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    private fun photo() = File(attachments, "a.bin").apply { parentFile?.mkdirs() }.writeText("x")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun assertGone() {
        assertFalse(keyfiles.exists())
        assertFalse(database.present)
        assertFalse(attachments.exists())
        assertFalse(marker.exists())
        assertTrue(bio.deletes > 0)
        assertEquals(StartRoute.ONBOARDING, startup().route())
    }

    @Test
    fun `everything goes, locked first, the keyfile before the rest`() {
        unlock()
        photo()
        val wipe = app()
        wipe.deleteEverything(Reauthenticated())
        assertEquals(WipeDiary.State.Finished, wipe.state.value)
        assertEquals(listOf("beforeKeyfile", "afterKeyfile", "stopWork", "database", "clear"), steps)
        assertEquals(SessionState.Locked, session.state.value)
        assertGone()
    }

    @Test
    fun `it needs the password typed just now, once`() {
        val proof = Reauthenticated().apply { consume() }
        val wipe = app()
        wipe.deleteEverything(proof)
        assertEquals(emptyList(), steps)
        assertTrue(keyfiles.exists())
        assertEquals(WipeDiary.State.Idle, wipe.state.value)
    }

    @Test
    fun `cut short before the keyfile is gone, the next start deletes nothing`() {
        unlock()
        photo()
        killAt = "beforeKeyfile"
        app().deleteEverything(Reauthenticated())
        assertTrue(marker.exists())
        killAt = null
        steps.clear()
        val next = app()
        assertEquals(StartRoute.LOCK, startup().route())
        assertFalse(marker.exists())
        next.finish() // even if asked to go on
        assertEquals(emptyList(), steps)
        assertTrue(keyfiles.exists() && database.present && File(attachments, "a.bin").exists())
        assertEquals(0, bio.deletes)
    }

    @Test
    fun `cut short at any step after it, the next start deletes the rest`() {
        for (at in listOf("afterKeyfile", "stopWork", "database", "clear")) {
            keyfiles.keyfile = dummyKeyfile()
            database.present = true
            bio.deletes = 0
            photo()
            unlock()
            killAt = at
            app().deleteEverything(Reauthenticated())
            assertFalse(keyfiles.exists(), at)
            killAt = null
            assertEquals(StartRoute.FINISH_WIPE, startup().route(), at)
            val again = app()
            again.finish()
            assertEquals(WipeDiary.State.Finished, again.state.value, at)
            assertFalse(database.present, at)
            assertFalse(attachments.exists(), at)
            assertEquals(StartRoute.ONBOARDING, startup().route(), at)
        }
    }

    @Test
    fun `a keyfile that cannot be deleted means nothing is deleted, and the lock screen says so`() {
        unlock()
        photo()
        keyfiles.deleteError = IOException("test")
        val wipe = app()
        wipe.deleteEverything(Reauthenticated())
        assertEquals("IO/IOException", wipe.takeRefused())
        assertNull(wipe.takeRefused(), "said twice")
        assertFalse(marker.exists())
        assertTrue(keyfiles.exists() && database.present && File(attachments, "a.bin").exists())
        assertEquals(listOf("beforeKeyfile"), steps)
    }

    @Test
    fun `a marker that cannot be written deletes nothing and leaves the app locked, not half open`() {
        unlock()
        marker = WipeMarker(File(dir, "missing")) // the folder does not exist: every write fails
        val wipe = app()
        wipe.deleteEverything(Reauthenticated())
        assertIs<WipeDiary.State.Refused>(wipe.state.value)
        assertEquals(SessionState.Locked, session.state.value)
        assertEquals(1, outside.cacheDrops, "no room was made for a second try")
        assertEquals(emptyList(), steps)
        assertTrue(keyfiles.exists() && database.present)
    }

    @Test
    fun `an Activity recreated while the wipe runs does not make it forget the marker`() {
        duringDelete = { startup().route() }
        killAt = "afterKeyfile"
        app().deleteEverything(Reauthenticated())
        assertTrue(marker.exists())
    }

    @Test
    fun `what cannot be removed keeps the marker and can be tried again`() {
        unlock()
        outside.error = IOException("test")
        val wipe = app()
        wipe.deleteEverything(Reauthenticated())
        assertIs<WipeDiary.State.Unfinished>(wipe.state.value)
        assertTrue(marker.exists())
        outside.error = null
        wipe.finish()
        assertEquals(WipeDiary.State.Finished, wipe.state.value)
        assertGone()
    }

    @Test
    fun `text that waits to be saved is dropped, not kept for the next diary`() {
        unlock()
        val waiting = Autosaver<String>(CoroutineScope(Dispatchers.Unconfined)) { throw IOException("disk full") }
        waiting.edit("chữ của nhật ký cũ")
        autosave.register(waiting)
        autosave.release(waiting)
        assertEquals(1, autosave.waiting.size)
        app().deleteEverything(Reauthenticated())
        assertEquals(emptyList(), autosave.waiting)
        assertNull(waiting.unsaved)
    }

    @Test
    fun `an unlock that ran while the keyfile was deleted does not open anything`() {
        var opened: Boolean? = null
        // It read the keyfile just before it went, after the first lock: only the second lock can refuse it.
        duringDelete = { opened = session.open(ByteArray(32) { 1 }, session.lockGeneration()) } // TEST FIXTURE ONLY
        app().afterTooManyFailures()
        assertEquals(true, opened)
        assertEquals(SessionState.Locked, session.state.value)
    }
}
