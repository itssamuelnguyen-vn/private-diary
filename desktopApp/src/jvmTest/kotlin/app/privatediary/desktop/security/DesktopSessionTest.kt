package app.privatediary.desktop.security

import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.outbox.newDek
import app.privatediary.desktop.outbox.options
import app.privatediary.desktop.tempDir
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * SPEC 5.5, 6.6: the desktop session holds DEK_desktop and the open outbox. On lock: Locked at once and the lock
 * listeners run (the UI clears the screen); then save the drafts (at most the save timeout), close the outbox (draft
 * keys and device secret key wiped) and wipe the DEK.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopSessionTest {
    private val root: Path = tempDir()
    private val direct = Executor { it.run() }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun openSession(session: DesktopSession, dek: ByteArray = newDek()): OutboxStore {
        val store = OutboxStore.initialize(root.resolve("outbox"), dek, "PC", options())
        assertTrue(session.open(dek, store, session.lockGeneration()))
        return store
    }

    private fun ByteArray.isWiped() = all { it == 0.toByte() }

    @Test
    fun `a new session is locked and refuses the outbox`() {
        val session = DesktopSession(cleanupExecutor = direct)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertFailsWith<SessionLockedException> { session.withOutbox { it.list() } }
    }

    @Test
    fun `an open session hands out the outbox`() {
        val session = DesktopSession(cleanupExecutor = direct)
        openSession(session)
        assertEquals(SessionState.UNLOCKED, session.state.value)
        assertEquals(0, session.withOutbox { it.list().size })
    }

    @Test
    fun `lock runs listeners, then saves, then closes the outbox and wipes the DEK`() {
        val session = DesktopSession(cleanupExecutor = direct)
        val dek = newDek()
        val store = openSession(session, dek)
        val keys = store.keyMaterial()
        val events = mutableListOf<String>()
        session.addLockListener { reason ->
            events += "listener:$reason:${session.state.value}"
            assertFailsWith<SessionLockedException> { session.withOutbox { it.list() } }
        }
        session.addSaveStep { outbox ->
            events += "save"
            outbox.newDraft(content(title = "chưa kịp lưu"))
        }
        session.lock(LockReason.USER)
        assertEquals(listOf("listener:USER:LOCKED", "save"), events)
        assertTrue(dek.isWiped())
        assertTrue(keys.all { it.isWiped() })
        assertFailsWith<OutboxException.Closed> { store.list() }
    }

    @Test
    fun `the save step result is on disk after the lock`() {
        val session = DesktopSession(cleanupExecutor = direct)
        val dek = newDek()
        val keep = dek.copyOf()
        openSession(session, dek)
        session.addSaveStep { it.newDraft(content(title = "chưa kịp lưu")) }
        session.lock(LockReason.IDLE)
        OutboxStore.open(root.resolve("outbox"), keep, options()).use { store ->
            assertEquals("chưa kịp lưu", store.list().single().title)
        }
    }

    @Test
    fun `a save step past the timeout does not stop the wipe`() {
        val session = DesktopSession(saveTimeoutMs = 100, cleanupExecutor = direct)
        val dek = newDek()
        val store = openSession(session, dek)
        val release = CountDownLatch(1)
        val late = AtomicReference<Throwable?>()
        val finished = CountDownLatch(1)
        session.addSaveStep { outbox ->
            // A slow step that ignores the interrupt sent at the timeout (like a blocked disk write).
            var released = false
            while (!released) {
                released = try {
                    release.await(10, TimeUnit.SECONDS)
                    true
                } catch (expected: InterruptedException) {
                    false
                }
            }
            try {
                outbox.newDraft(content())
            } catch (e: OutboxException) {
                late.set(e)
            } finally {
                finished.countDown()
            }
        }
        val start = System.nanoTime()
        session.lock(LockReason.SLEEP)
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5))
        assertTrue(dek.isWiped())
        assertFailsWith<OutboxException.Closed> { store.list() }
        release.countDown()
        assertTrue(finished.await(10, TimeUnit.SECONDS))
        assertIs<OutboxException.Closed>(late.get())
    }

    @Test
    fun `a failing save step does not stop the next one nor the wipe`() {
        val session = DesktopSession(cleanupExecutor = direct)
        val dek = newDek()
        openSession(session, dek)
        var second = false
        session.addSaveStep { error("boom") }
        session.addSaveStep { second = true }
        session.lock(LockReason.USER)
        assertTrue(second)
        assertTrue(dek.isWiped())
    }

    @Test
    fun `an unlock that started before a lock is refused and wiped`() {
        val session = DesktopSession(cleanupExecutor = direct)
        val generation = session.lockGeneration()
        session.lock(LockReason.SLEEP) // e.g. the laptop went to sleep while Argon2id ran
        val dek = newDek()
        val store = OutboxStore.initialize(root.resolve("outbox"), dek, "PC", options())
        val keys = store.keyMaterial()
        assertFalse(session.open(dek, store, generation))
        assertEquals(SessionState.LOCKED, session.state.value)
        assertTrue(dek.isWiped())
        assertTrue(keys.all { it.isWiped() })
    }

    @Test
    fun `unlock listeners run when the session opens`() {
        val session = DesktopSession(cleanupExecutor = direct)
        var unlocked = 0
        session.addUnlockListener { unlocked++ }
        openSession(session)
        assertEquals(1, unlocked)
    }

    @Test
    fun `the default cleanup runs on its own thread and can be awaited`() {
        val session = DesktopSession()
        val dek = newDek()
        openSession(session, dek)
        val thread = AtomicReference<Thread>()
        session.addSaveStep { thread.set(Thread.currentThread()) }
        session.lock(LockReason.USER)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertTrue(session.awaitCleanup(10_000))
        assertTrue(dek.isWiped())
        assertFalse(thread.get() === Thread.currentThread())
    }

    /** Seen from a lock listener, only the cleanup of an earlier lock is done: it must not count. */
    @Test
    fun `whoever sees LOCKED waits for the cleanup of this lock, not an earlier one`() {
        val session = DesktopSession()
        openSession(session)
        session.lock(LockReason.USER)
        assertTrue(session.awaitCleanup(10_000))

        val saving = CountDownLatch(1)
        session.addSaveStep { saving.await(10, TimeUnit.SECONDS) }
        var seenFromListener: Boolean? = null
        session.addLockListener { seenFromListener = session.awaitCleanup(50) }
        openSession(session)
        session.lock(LockReason.USER)
        assertEquals(false, seenFromListener, "the cleanup of this lock has not even started")
        assertFalse(session.awaitCleanup(50), "it is still saving")
        saving.countDown()
        assertTrue(session.awaitCleanup(10_000))
    }

    @Test
    fun `toString never prints the DEK`() {
        assertEquals("DesktopSession(LOCKED)", DesktopSession(cleanupExecutor = direct).toString())
    }
}
