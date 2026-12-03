package app.privatediary.security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 6.6: lock when the app has been in the background longer than the timeout, measured with elapsedRealtime. */
class AutoLockTimerTest {
    private val clock = FakeClock()
    private val timer = AutoLockTimer(clock, timeoutMs = 30_000)

    @Test
    fun neverBackgroundedNeverLocks() {
        assertFalse(timer.shouldLockOnForeground())
    }

    @Test
    fun locksOnlyOnceTheTimeoutHasElapsed() {
        timer.onBackground()
        clock.elapsedMs += 29_999
        assertFalse(timer.shouldLockOnForeground())
        clock.elapsedMs += 1
        assertTrue(timer.shouldLockOnForeground())
    }

    @Test
    fun foregroundClearsTheMark() {
        timer.onBackground()
        timer.onForeground()
        clock.elapsedMs += 60_000
        assertFalse(timer.shouldLockOnForeground())
    }

    @Test
    fun zeroTimeoutLocksImmediately() {
        val immediate = AutoLockTimer(clock, timeoutMs = 0)
        immediate.onBackground()
        assertTrue(immediate.shouldLockOnForeground())
    }

    @Test
    fun defaultTimeoutIsThirtySeconds() {
        assertTrue(AutoLockTimer.DEFAULT_TIMEOUT_MS == 30_000L)
    }
}
