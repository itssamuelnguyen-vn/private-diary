package app.privatediary.security

import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.delay

/**
 * SPEC 6.6 order on lock: save → close the database → wipe the DEK. The session is Locked at once (UI and new
 * queries); the cleanup runs on one dedicated thread, in order, within 2 s: past that, the database is closed and
 * the DEK wiped anyway. A new unlock waits for the previous cleanup.
 */
class SessionCleanupTest {
    private val session = SessionManager(saveTimeoutMs = 300)
    private val events = Collections.synchronizedList(mutableListOf<String>())

    private fun dek() = ByteArray(32) { 9 }

    @Test
    fun lockIsImmediateAndCleanupRunsSaveThenCloseThenWipe() {
        val dek = dek()
        session.open(dek, session.lockGeneration())
        session.addSaveStep { events += "save:" + session.state.value + ":" + dek.all { it == 0.toByte() } }
        session.addCloseStep { events += "close:" + dek.all { it == 0.toByte() } }
        session.addLockListener { events += "listener" }
        session.lock()
        assertEquals(SessionState.Locked, session.state.value, "locked before lock() returns")
        assertTrue(session.awaitCleanup(5_000))
        assertTrue(dek.all { it == 0.toByte() })
        assertEquals(listOf("listener", "save:Locked:false", "close:false"), events.toList())
    }

    @Test
    fun theHandOffStepSeesTheDekAfterTheSaveAndBeforeTheCloseAndTheWipe() {
        // Phase 4b-4: the automatic backup copies the DEK here; the array itself is wiped right after, as always.
        val dek = dek()
        session.open(dek, session.lockGeneration())
        session.addSaveStep { events += "save" }
        session.addHandOffStep { given -> events += "handoff:" + given.contentEquals(dek()) + ":" + (given === dek) }
        session.addCloseStep { events += "close" }
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertEquals(listOf("save", "handoff:true:true", "close"), events.toList())
        assertTrue(dek.all { it == 0.toByte() })
    }

    @Test
    fun aFailingHandOffNeverStopsTheCloseOrTheWipe() {
        val dek = dek()
        session.open(dek, session.lockGeneration())
        session.addHandOffStep { error("test: hand-off failed") }
        session.addCloseStep { events += "close" }
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertEquals(listOf("close"), events.toList())
        assertTrue(dek.all { it == 0.toByte() })
    }

    @Test
    fun noHandOffWhenThereWasNoDek() {
        session.addHandOffStep { events += "handoff" }
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertTrue(events.isEmpty())
    }

    @Test
    fun aHangingSaveIsCutAfterTheTimeoutAndTheDatabaseIsStillClosed() {
        val dek = dek()
        session.open(dek, session.lockGeneration())
        session.addSaveStep {
            delay(10_000) // a save that hangs (suspended in Room)
            events += "saved"
        }
        session.addCloseStep { events += "close" }
        val start = System.nanoTime()
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        val tookMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(tookMs < 2_000, "the save timeout did not apply: $tookMs ms")
        assertEquals(listOf("close"), events.toList())
        assertTrue(dek.all { it == 0.toByte() })
    }

    @Test
    fun cleanupStepsRunOnOneThreadAndKnowTheyMayUseTheDatabase() {
        session.open(dek(), session.lockGeneration())
        val threads = Collections.synchronizedSet(mutableSetOf<Thread>())
        session.addSaveStep {
            threads += Thread.currentThread()
            events += "save-access:" + session.cleanupAccess()
        }
        session.addCloseStep {
            threads += Thread.currentThread()
            events += "close-access:" + session.cleanupAccess()
        }
        assertFalse(session.cleanupAccess(), "ordinary callers never get cleanup access")
        session.lock()
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertEquals(1, threads.size, "one dedicated cleanup thread")
        assertTrue(events.all { it.endsWith(":true") }, events.toString())
    }

    @Test
    fun lockThenUnlockAtOnceWaitsForThePreviousCleanup() {
        val first = dek()
        session.open(first, session.lockGeneration())
        val release = CountDownLatch(1)
        session.addSaveStep { while (release.count > 0) delay(10) }
        session.lock()
        val second = ByteArray(32) { 4 }
        session.open(second, session.lockGeneration())
        assertEquals(SessionState.Unlocked, session.state.value)
        assertFalse(session.awaitCleanup(50), "cleanup still running")
        release.countDown()
        assertTrue(session.awaitCleanup(5_000))
        assertTrue(first.all { it == 0.toByte() }, "the old DEK is wiped")
        session.withDek { assertTrue(it.all { b -> b == 4.toByte() }, "the new DEK is untouched") }
    }
}
