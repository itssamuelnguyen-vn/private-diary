package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.newDek
import app.privatediary.desktop.outbox.options
import app.privatediary.desktop.tempDir
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SPEC 5.5, 9.2: the desktop locks after 5 minutes without input, when the Windows session locks (Win+L) and when
 * the machine goes to sleep. Time comes from a fake monotonic clock.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class AutoLockTest {
    private val root: Path = tempDir()
    private val clock = FakeClock()
    private val session = DesktopSession(cleanupExecutor = Executor { it.run() })
    private val autoLock = AutoLock(session, clock)
    private val reasons = mutableListOf<LockReason>()

    init {
        session.addLockListener { reasons += it }
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun unlock() {
        val dek = newDek()
        val store = OutboxStore.initialize(root.resolve("outbox"), dek, "PC", options())
        assertTrue(session.open(dek, store, session.lockGeneration()))
    }

    @Test
    fun `the idle timeout is 5 minutes`() {
        assertEquals(5 * 60_000L, AutoLock.DEFAULT_IDLE_TIMEOUT_MS)
        assertEquals(AutoLock.DEFAULT_IDLE_TIMEOUT_MS, autoLock.idleTimeoutMs)
    }

    @Test
    fun `no input for 5 minutes locks, not a millisecond earlier`() {
        unlock()
        clock.advance(AutoLock.DEFAULT_IDLE_TIMEOUT_MS - 1)
        autoLock.tick()
        assertEquals(SessionState.UNLOCKED, session.state.value)
        clock.advance(1)
        autoLock.tick()
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals(listOf(LockReason.IDLE), reasons)
    }

    @Test
    fun `input restarts the idle window`() {
        unlock()
        clock.advance(4 * 60_000)
        autoLock.onUserActivity()
        clock.advance(4 * 60_000)
        autoLock.tick()
        assertEquals(SessionState.UNLOCKED, session.state.value)
        clock.advance(60_000)
        autoLock.tick()
        assertEquals(SessionState.LOCKED, session.state.value)
    }

    @Test
    fun `the idle window starts at unlock, not at the last input of an earlier session`() {
        unlock()
        autoLock.onUserActivity()
        session.lock(LockReason.USER)
        clock.advance(60 * 60_000)
        unlock()
        autoLock.tick()
        assertEquals(SessionState.UNLOCKED, session.state.value)
    }

    @Test
    fun `ticks while locked do nothing`() {
        clock.advance(60 * 60_000)
        autoLock.tick()
        assertEquals(emptyList(), reasons)
    }

    @Test
    fun `a Windows session lock locks at once`() {
        unlock()
        autoLock.onSystemEvent(SystemEvent.SESSION_LOCKED)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals(listOf(LockReason.WINDOWS_SESSION_LOCKED), reasons)
    }

    @Test
    fun `sleep locks at once`() {
        unlock()
        autoLock.onSystemEvent(SystemEvent.SUSPEND)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals(listOf(LockReason.SLEEP), reasons)
    }

    @Test
    fun `the display turning off locks at once`() {
        unlock()
        autoLock.onSystemEvent(SystemEvent.DISPLAY_OFF)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals(listOf(LockReason.DISPLAY_OFF), reasons)
    }

    @Test
    fun `a system event while locked still cancels an unlock in progress`() {
        val generation = session.lockGeneration()
        autoLock.onSystemEvent(SystemEvent.SUSPEND)
        assertTrue(session.lockGeneration() > generation)
    }

    @Test
    fun `an attached event source locks the session until detached`() {
        var listener: ((SystemEvent) -> Unit)? = null
        val source = SystemEventSource { l ->
            listener = l
            AutoCloseable { listener = null }
        }
        val attached = autoLock.attach(source)
        unlock()
        listener?.invoke(SystemEvent.SESSION_LOCKED)
        assertEquals(SessionState.LOCKED, session.state.value)
        attached.close()
        assertNull(listener)
    }

    @Test
    fun `scheduled ticks lock an idle session`() {
        unlock()
        val locked = CountDownLatch(1)
        session.addLockListener { locked.countDown() }
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        try {
            autoLock.startTicking(scheduler, periodMs = 10).use {
                clock.advance(AutoLock.DEFAULT_IDLE_TIMEOUT_MS)
                assertTrue(locked.await(10, TimeUnit.SECONDS))
            }
        } finally {
            scheduler.shutdownNow()
        }
        assertEquals(listOf(LockReason.IDLE), reasons)
    }

    @Test
    fun `a sleep notice is answered only once the DEK is wiped`() {
        // Review 7e-D L2: the cleanup runs on its own thread, slowly; the sleep notice waits for it, Win+L does not.
        val slowly = Executor { task ->
            Thread {
                Thread.sleep(SLOW_MS)
                task.run()
            }.start()
        }
        val slow = DesktopSession(cleanupExecutor = slowly)
        val sleepLock = AutoLock(slow, clock)
        fun open(): ByteArray {
            val dek = newDek()
            val store = OutboxStore.initialize(root.resolve("outbox-" + System.nanoTime()), dek, "PC", options())
            assertTrue(slow.open(dek, store, slow.lockGeneration()))
            return dek
        }
        val dek = open()
        sleepLock.onSystemEvent(SystemEvent.SUSPEND)
        assertTrue(slow.awaitCleanup(0), "cleanup done before the sleep notice was answered")
        assertTrue(dek.all { it == 0.toByte() }, "the DEK is wiped")
        open()
        sleepLock.onSystemEvent(SystemEvent.SESSION_LOCKED)
        kotlin.test.assertFalse(slow.awaitCleanup(0), "Win+L does not wait")
        assertTrue(slow.awaitCleanup(5_000))
    }

    @Test
    fun `on a sleep notice a slow save is cut short so the DEK is wiped in time`() {
        // Review PR #154 T3: the save may take up to 2 s otherwise, longer than the wait for the sleep notice.
        val session = DesktopSession()
        session.addSaveStep { Thread.sleep(STUCK_SAVE_MS) }
        val dek = newDek()
        val store = OutboxStore.initialize(root.resolve("outbox-stuck"), dek, "PC", options())
        assertTrue(session.open(dek, store, session.lockGeneration()))
        AutoLock(session, clock).onSystemEvent(SystemEvent.SUSPEND)
        assertTrue(session.awaitCleanup(0), "answered only after the cleanup")
        assertTrue(dek.all { it == 0.toByte() }, "the DEK is wiped")
    }

    private companion object {
        const val SLOW_MS = 300L
        const val STUCK_SAVE_MS = 5_000L
    }
}
