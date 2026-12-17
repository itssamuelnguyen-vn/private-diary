package app.privatediary.security

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 6.6 and 10.2: after locking, SessionManager no longer holds the DEK. */
class SessionManagerTest {
    private val session = SessionManager()

    private fun dek() = ByteArray(32) { (it + 1).toByte() }

    /** BACKLOG "awaitCleanup ... lượt dọn cũ": from a lock listener, only the earlier cleanup is done. */
    @Test
    fun whoeverSeesLockedWaitsForTheCleanupOfThisLockNotAnEarlierOne() {
        session.open(dek(), session.lockGeneration())
        session.lock()
        assertTrue(session.awaitCleanup(5_000))

        val closing = CountDownLatch(1)
        session.addCloseStep { closing.await(5, TimeUnit.SECONDS) }
        var seenFromListener: Boolean? = null
        session.addLockListener { seenFromListener = session.awaitCleanup(50) }
        session.open(dek(), session.lockGeneration())
        session.lock()
        assertEquals(false, seenFromListener, "the cleanup of this lock has not even started")
        assertFalse(session.awaitCleanup(50), "it is still closing")
        closing.countDown()
        assertTrue(session.awaitCleanup(5_000))
    }

    @Test
    fun aListenerThatThrowsStillLetsTheCleanupRunAndWipeTheDek() {
        val dek = dek()
        session.addLockListener { error("a broken listener") }
        session.open(dek, session.lockGeneration())
        assertFailsWith<IllegalStateException> { session.lock() }
        assertTrue(session.awaitCleanup(5_000))
        assertTrue(dek.all { it == 0.toByte() })
    }

    @Test
    fun startsLockedAndOpensWithTheDek() {
        assertEquals(SessionState.Locked, session.state.value)
        val dek = dek()
        session.open(dek, session.lockGeneration())
        assertEquals(SessionState.Unlocked, session.state.value)
        session.withDek { assertContentEquals(dek(), it) }
    }

    @Test
    fun lockWipesTheDekArrayAndRefusesFurtherUse() {
        val dek = dek()
        session.open(dek, session.lockGeneration())
        session.lock()
        assertTrue(session.awaitCleanup(5_000))
        assertTrue(dek.all { it == 0.toByte() }, "the DEK array must be zeroed, not just dropped")
        assertEquals(SessionState.Locked, session.state.value)
        assertFailsWith<SessionLockedException> { session.withDek { } }
    }

    @Test
    fun openingAgainWipesThePreviousDek() {
        val first = dek()
        session.open(first, session.lockGeneration())
        session.open(dek(), session.lockGeneration())
        assertTrue(first.all { it == 0.toByte() })
    }

    @Test
    fun lockRunsTheLockListeners() {
        var called = 0
        session.addLockListener { called++ }
        session.open(dek(), session.lockGeneration())
        session.lock()
        assertEquals(1, called)
    }

    @Test
    fun lockWaitsForAnOperationThatIsUsingTheDek() {
        session.open(dek(), session.lockGeneration())
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        var seenDuringOperation: ByteArray? = null
        val worker = thread {
            session.withDek { dek ->
                inside.countDown()
                release.await(5, TimeUnit.SECONDS)
                seenDuringOperation = dek.copyOf()
            }
        }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val locker = thread { session.lock() }
        locker.join(200)
        assertTrue(locker.isAlive, "lock() must wait until withDek returns")
        release.countDown()
        worker.join()
        locker.join()
        assertContentEquals(dek(), seenDuringOperation, "the DEK was wiped while still in use")
        assertFalse(session.state.value == SessionState.Unlocked)
    }

    @Test
    fun openRefusesAndWipesTheDekWhenALockHappenedSinceTheUnlockStarted() {
        // Review finding 3: an unlock that started before a lock must not open the session afterwards.
        val generation = session.lockGeneration()
        session.lock() // screen off while Argon2id runs: the session was already locked, nothing to wipe
        val dek = dek()
        assertFalse(session.open(dek, generation))
        assertEquals(SessionState.Locked, session.state.value)
        assertTrue(dek.all { it == 0.toByte() })
        assertFailsWith<SessionLockedException> { session.withDek { } }
    }

    @Test
    fun openWithTheCurrentGenerationSucceeds() {
        session.lock()
        assertTrue(session.open(dek(), session.lockGeneration()))
        assertEquals(SessionState.Unlocked, session.state.value)
    }

    @Test
    fun lockListenersRunEvenWhenAlreadyLockedAndCanBeRemoved() {
        var called = 0
        val listener: () -> Unit = { called++ }
        session.addLockListener(listener)
        session.lock()
        assertEquals(1, called, "onboarding hides the recovery key on a lock event with no session")
        session.removeLockListener(listener)
        session.lock()
        assertEquals(1, called)
    }
}
