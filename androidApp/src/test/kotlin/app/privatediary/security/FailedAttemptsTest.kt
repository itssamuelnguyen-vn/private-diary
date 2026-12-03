package app.privatediary.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest

/** SPEC 4.2: 5 failures → 30 s, then doubling, at most 1 hour; elapsedRealtime + BOOT_COUNT, never wall-clock time. */
class FailedAttemptsTest {
    private val clock = FakeClock()
    private val store = InMemoryAttemptStore()
    private val attempts = FailedAttempts(store, clock)

    private suspend fun fail(times: Int) =
        repeat(times) { assertIs<FailedAttempts.Gate.Proceed>(attempts.beforeAttempt()) }

    @Test
    fun lockoutScheduleMatchesSpec() {
        for (f in 0..4) assertEquals(0L, LockoutPolicy.lockoutMs(f), "failures=$f")
        assertEquals(30_000L, LockoutPolicy.lockoutMs(5))
        assertEquals(60_000L, LockoutPolicy.lockoutMs(6))
        assertEquals(120_000L, LockoutPolicy.lockoutMs(7))
        assertEquals(1_920_000L, LockoutPolicy.lockoutMs(11))
        assertEquals(3_600_000L, LockoutPolicy.lockoutMs(12)) // 3,840 s capped at 1 hour
        assertEquals(3_600_000L, LockoutPolicy.lockoutMs(100))
        assertEquals(3_600_000L, LockoutPolicy.lockoutMs(Int.MAX_VALUE))
    }

    @Test
    fun attemptIsCountedAndSavedBeforeItIsAllowedToRun() = runTest {
        assertIs<FailedAttempts.Gate.Proceed>(attempts.beforeAttempt())
        // Saved as a failure already: if the process dies during the KDF, the attempt still counts.
        assertEquals(1, store.saves.size)
        assertEquals(1, store.stored.failures)
    }

    @Test
    fun fifthFailureLocksForThirtySecondsOnTheMonotonicClock() = runTest {
        fail(5)
        assertEquals(30_000L, attempts.remainingLockoutMs())
        clock.elapsedMs += 29_999
        val gate = attempts.beforeAttempt()
        assertIs<FailedAttempts.Gate.LockedOut>(gate)
        assertEquals(1L, gate.remainingMs)
        assertEquals(5, store.stored.failures, "a refused attempt is not counted")
        clock.elapsedMs += 1
        assertIs<FailedAttempts.Gate.Proceed>(attempts.beforeAttempt())
        assertEquals(60_000L, attempts.remainingLockoutMs())
    }

    @Test
    fun countSurvivesAnAppRestart() = runTest {
        fail(5)
        val afterRestart = FailedAttempts(store, clock)
        assertIs<FailedAttempts.Gate.LockedOut>(afterRestart.beforeAttempt())
    }

    @Test
    fun rebootRestartsTheFullLockoutInsteadOfEndingIt() = runTest {
        fail(5)
        clock.elapsedMs += 30_000
        fail(1) // 6th failure: 60 s
        clock.elapsedMs += 50_000
        // Reboot: elapsedRealtime restarts near 0 and BOOT_COUNT grows.
        clock.boot = 8
        clock.elapsedMs = 20_000
        assertEquals(60_000L, attempts.remainingLockoutMs())
        clock.elapsedMs += 59_999
        assertEquals(1L, attempts.remainingLockoutMs())
    }

    @Test
    fun elapsedTimeGoingBackwardsIsTreatedAsAReboot() = runTest {
        clock.boot = null // device that does not report BOOT_COUNT
        fail(5)
        clock.elapsedMs -= 1_000_000
        assertEquals(30_000L, attempts.remainingLockoutMs())
    }

    @Test
    fun onlySuccessResetsTheCounter() = runTest {
        fail(3)
        assertEquals(3, store.stored.failures)
        attempts.onSuccess()
        assertEquals(0, store.stored.failures)
        assertEquals(0L, attempts.remainingLockoutMs())
    }

    @Test
    fun overlappingAttemptsAreAllCounted() = runTest {
        // Review finding 8: two lock screens (multi-window) must not get two guesses for the price of one.
        val gates = List(4) { async { attempts.beforeAttempt() } }.awaitAll()
        assertTrue(gates.all { it is FailedAttempts.Gate.Proceed })
        assertEquals(4, store.stored.failures)
    }

    @Test
    fun overlappingAttemptsCannotSkipTheLockout() = runTest {
        fail(4)
        val gates = List(3) { async { attempts.beforeAttempt() } }.awaitAll()
        assertEquals(1, gates.count { it is FailedAttempts.Gate.Proceed }, "only the 5th attempt may run")
        assertEquals(5, store.stored.failures)
    }

    @Test
    fun corruptAttemptFileFailsClosed() = runTest {
        // Review finding 9: an unreadable counter is replaced by "locked out", never by "no failures".
        val replaced = DataStoreAttemptStore.recordOf(DataStoreAttemptStore.corruptionReplacement())
        assertTrue(replaced.failures >= LockoutPolicy.FAILURES_BEFORE_LOCKOUT)
        val afterCorruption = FailedAttempts(InMemoryAttemptStore(replaced), clock)
        assertEquals(LockoutPolicy.FIRST_LOCKOUT_MS, afterCorruption.remainingLockoutMs())
        assertIs<FailedAttempts.Gate.LockedOut>(afterCorruption.beforeAttempt())
        // Also on a device that does not report BOOT_COUNT.
        val noBootCount = FailedAttempts(InMemoryAttemptStore(replaced), FakeClock(boot = null))
        assertEquals(LockoutPolicy.FIRST_LOCKOUT_MS, noBootCount.remainingLockoutMs())
    }
}
