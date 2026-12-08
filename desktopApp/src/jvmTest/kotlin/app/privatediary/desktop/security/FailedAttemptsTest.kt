package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.tempDir
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame

/**
 * Desktop password attempts: the numbers of SPEC 4.2 (5 failures → 30 s, doubling, at most 1 h). The attempt is
 * counted on disk BEFORE the KDF; a restart of the app restarts the lockout in full (no trustworthy clock across
 * runs); an unreadable counter file fails closed.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class FailedAttemptsTest {
    private val dir: Path = tempDir()
    private val file: Path = dir.resolve("attempts.json")
    private val clock = FakeClock()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private val sleeps = mutableListOf<Long>()

    private fun attempts() = FailedAttempts(file, clock)

    private fun attempts(files: FileOps) = FailedAttempts(file, clock, files, sleep = { sleeps += it })

    private fun fail(a: FailedAttempts, times: Int) = repeat(times) {
        assertEquals(FailedAttempts.Gate.Proceed, a.beforeAttempt())
    }

    @Test
    fun `the policy follows SPEC 4_2`() {
        assertEquals(0, LockoutPolicy.lockoutMs(4))
        assertEquals(30_000, LockoutPolicy.lockoutMs(5))
        assertEquals(60_000, LockoutPolicy.lockoutMs(6))
        assertEquals(1_920_000, LockoutPolicy.lockoutMs(11))
        assertEquals(3_600_000, LockoutPolicy.lockoutMs(12))
        assertEquals(3_600_000, LockoutPolicy.lockoutMs(Int.MAX_VALUE))
    }

    @Test
    fun `an attempt is on disk as soon as beforeAttempt returns`() {
        assertFalse(file.exists())
        fail(attempts(), 1)
        // A process killed during the KDF: the next run reads the count from the file.
        assertEquals(1, attempts().failures())
        assertEquals("""{"failures":1}""", file.readText())
    }

    @Test
    fun `four failures do not lock and the fifth locks for 30 seconds`() {
        val a = attempts()
        fail(a, 5)
        assertEquals(FailedAttempts.Gate.LockedOut(30_000), a.beforeAttempt())
        clock.advance(29_999)
        assertEquals(FailedAttempts.Gate.LockedOut(1), a.beforeAttempt())
        assertEquals(5, a.failures())
        clock.advance(1)
        assertEquals(FailedAttempts.Gate.Proceed, a.beforeAttempt())
        assertEquals(FailedAttempts.Gate.LockedOut(60_000), a.beforeAttempt())
    }

    @Test
    fun `a refused attempt is not counted`() {
        val a = attempts()
        fail(a, 5)
        repeat(3) { a.beforeAttempt() }
        assertEquals(5, attempts().failures())
    }

    @Test
    fun `success resets the count on disk`() {
        val a = attempts()
        fail(a, 5)
        clock.advance(30_000)
        fail(a, 1)
        a.onSuccess()
        assertEquals(0, attempts().failures())
        assertEquals(0, a.remainingLockoutMs())
    }

    @Test
    fun `restarting the app restarts the lockout in full`() {
        fail(attempts(), 5)
        clock.advance(25_000)
        val restarted = attempts()
        assertEquals(30_000, restarted.remainingLockoutMs())
        clock.advance(29_999)
        assertEquals(FailedAttempts.Gate.LockedOut(1), restarted.beforeAttempt())
    }

    @Test
    fun `an unreadable counter file fails closed`() {
        for (content in listOf("garbage", "", """{"failures":-1}""", """{"failures":"0"}""", """{"x":0}""")) {
            file.writeText(content)
            val a = attempts()
            assertEquals(LockoutPolicy.FAILURES_BEFORE_LOCKOUT, a.failures(), content)
            assertEquals(30_000, a.remainingLockoutMs(), content)
        }
        file.writeBytes(ByteArray(FailedAttempts.MAX_FILE_BYTES + 1) { ' '.code.toByte() })
        assertEquals(30_000, attempts().remainingLockoutMs())
    }

    @Test
    fun `a missing file is zero failures`() {
        assertEquals(0, attempts().failures())
        assertEquals(FailedAttempts.Gate.Proceed, attempts().beforeAttempt())
    }

    @Test
    fun `a missing file is a lockout once a keyfile exists`() {
        val a = FailedAttempts(file, clock, keyfileExists = { true })
        assertEquals(LockoutPolicy.FAILURES_BEFORE_LOCKOUT, a.failures())
        assertEquals(30_000, a.remainingLockoutMs())
    }

    @Test
    fun `the count never overflows`() {
        file.writeText("""{"failures":${Int.MAX_VALUE}}""")
        val a = attempts()
        assertEquals(LockoutPolicy.MAX_LOCKOUT_MS, a.remainingLockoutMs())
        clock.advance(LockoutPolicy.MAX_LOCKOUT_MS)
        assertEquals(FailedAttempts.Gate.Proceed, a.beforeAttempt())
        assertEquals(Int.MAX_VALUE, a.failures())
    }

    @Test
    fun `a counter file held for a moment is written after a few retries`() {
        val a = attempts(HeldCounterFile(heldMoves = 2))
        assertEquals(FailedAttempts.Gate.Proceed, a.beforeAttempt())
        assertEquals(listOf(50L, 100L), sleeps)
        assertEquals("""{"failures":1}""", file.readText())
    }

    @Test
    fun `a sharing violation is retried like a refused access`() {
        val held = HeldCounterFile(heldMoves = 1) {
            FileSystemException("attempts.json", null, "The process cannot access the file because it is being used")
        }
        assertEquals(FailedAttempts.Gate.Proceed, attempts(held).beforeAttempt())
        assertEquals(listOf(50L), sleeps)
    }

    @Test
    fun `a counter file held for good refuses the attempt after about two seconds`() {
        fail(attempts(), 2)
        val a = attempts(HeldCounterFile(heldMoves = Int.MAX_VALUE))
        val busy = assertFailsWith<AttemptsFileBusy> { a.beforeAttempt() }
        assertEquals(listOf(50L, 100L, 200L, 400L, 400L, 400L, 400L), sleeps)
        assertEquals(1_950L, sleeps.sum())
        assertFalse(FailedAttempts.FILE_NAME in busy.message.orEmpty(), "no file name in the message")
        // Not counted in memory or on disk: the caller must not run the KDF.
        assertEquals(2, a.failures())
        assertEquals("""{"failures":2}""", file.readText())
    }

    @Test
    fun `a reset that cannot be written keeps the count`() {
        fail(attempts(), 3)
        val held = HeldCounterFile()
        val a = attempts(held)
        a.failures()
        held.heldMoves = Int.MAX_VALUE
        assertFailsWith<AttemptsFileBusy> { a.onSuccess() }
        assertEquals(3, a.failures())
        assertEquals("""{"failures":3}""", file.readText())
    }

    @Test
    fun `a counter file or folder that is gone is not retried`() {
        val gone = java.nio.file.NoSuchFileException("attempts.json")
        val a = attempts(HeldCounterFile(heldMoves = 1) { gone })
        assertSame(gone, assertFailsWith<IOException> { a.beforeAttempt() })
        assertEquals(emptyList(), sleeps)
    }

    @Test
    fun `an error that is not a held file is not retried`() {
        val diskFull = IOException("test: disk full")
        val a = attempts(HeldCounterFile(heldMoves = 1) { diskFull })
        assertSame(diskFull, assertFailsWith<IOException> { a.beforeAttempt() })
        assertEquals(emptyList(), sleeps)
        assertEquals(0, a.failures())
    }
}
