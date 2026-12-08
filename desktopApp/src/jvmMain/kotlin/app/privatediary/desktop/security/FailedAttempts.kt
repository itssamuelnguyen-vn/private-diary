package app.privatediary.desktop.security

import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** SPEC 4.2 numbers, used on the desktop too: 5 failures → 30 s, then doubling for every further one, at most 1 h. */
object LockoutPolicy {
    const val FAILURES_BEFORE_LOCKOUT: Int = 5
    const val FIRST_LOCKOUT_MS: Long = 30_000L
    const val MAX_LOCKOUT_MS: Long = 3_600_000L
    private const val MAX_SHIFT = 7 // 30 s * 2^7 > 1 h

    fun lockoutMs(failures: Int): Long {
        if (failures < FAILURES_BEFORE_LOCKOUT) return 0
        val shift = failures - FAILURES_BEFORE_LOCKOUT
        return if (shift >= MAX_SHIFT) MAX_LOCKOUT_MS else minOf(MAX_LOCKOUT_MS, FIRST_LOCKOUT_MS shl shift)
    }
}

/**
 * Desktop password attempt limiting (SPEC 4.2 rules, SPEC 6.5). The count lives in `attempts.json`
 * (`{"failures":N}`, no secret) in the data directory.
 *
 * [beforeAttempt] counts the attempt as a failure and writes it atomically to disk BEFORE the caller runs Argon2id;
 * only [onSuccess] resets the count, so killing the app during the KDF still costs an attempt.
 *
 * Time: the desktop has no clock that survives a restart and that the user cannot set, so the lockout window is
 * measured on [clock] from the last counted attempt of this run, and on the first read of a run it restarts in full
 * from that moment: restarting the app only makes a lockout longer. An unreadable file fails closed (as if the 5th
 * wrong password had just been typed), never to 0; so does a missing file once [keyfileExists] (setup writes the
 * file with 0 before the keyfile, so after setup it is missing only if someone deleted it). One app instance at a
 * time (instance lock), so no two writers.
 *
 * Windows refuses to replace a file another program holds open (antivirus, search indexer, OneDrive), so a write
 * that fails that way is tried again: [SAVE_TRIES] tries over about 2 s ([retryDelayMs]), waiting with [sleep]. When
 * they all fail it throws [AttemptsFileBusy]; the count in memory and on disk stays as it was (fail-closed).
 */
class FailedAttempts(
    private val file: Path,
    private val clock: MonotonicClock,
    private val files: FileOps = FileOps.SYSTEM,
    private val keyfileExists: () -> Boolean = { false },
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    sealed interface Gate {
        data object Proceed : Gate

        data class LockedOut(val remainingMs: Long) : Gate
    }

    private var loaded = false
    private var count = 0
    private var anchorMs = 0L

    @Synchronized
    fun failures(): Int {
        load()
        return count
    }

    @Synchronized
    fun remainingLockoutMs(): Long {
        load()
        return remaining()
    }

    /**
     * [Gate.LockedOut] while locked out (not counted). Otherwise counts this attempt, durably, and returns
     * [Gate.Proceed]. Throws [AttemptsFileBusy] (the file stayed held) or another `IOException` if the count cannot
     * be written: the caller must not run the KDF then.
     */
    @Synchronized
    fun beforeAttempt(): Gate {
        load()
        val left = remaining()
        if (left > 0) return Gate.LockedOut(left)
        val next = if (count == Int.MAX_VALUE) count else count + 1
        save(next)
        count = next
        anchorMs = clock.nowMs()
        return Gate.Proceed
    }

    /**
     * After a successful unlock, and at setup before the keyfile: the count is 0 on disk. Throws [AttemptsFileBusy]
     * or another `IOException`; the count is then unchanged.
     */
    @Synchronized
    fun onSuccess() {
        load()
        save(0)
        count = 0
    }

    private fun load() {
        if (loaded) return
        count = readCount()
        anchorMs = clock.nowMs()
        loaded = true
    }

    private fun remaining(): Long = (anchorMs + LockoutPolicy.lockoutMs(count) - clock.nowMs()).coerceAtLeast(0)

    private fun readCount(): Int {
        val bytes = try {
            AtomicFiles.readBounded(file, MAX_FILE_BYTES)
        } catch (expectedMissing: NoSuchFileException) {
            return if (keyfileExists()) LockoutPolicy.FAILURES_BEFORE_LOCKOUT else 0
        } catch (ignoredUnreadable: IOException) {
            null
        }
        return bytes?.let(::parse) ?: LockoutPolicy.FAILURES_BEFORE_LOCKOUT
    }

    private fun parse(bytes: ByteArray): Int? = try {
        val root = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        val value = root?.takeIf { it.keys == setOf(KEY) }?.get(KEY) as? JsonPrimitive
        value?.takeIf { !it.isString }?.intOrNull?.takeIf { it >= 0 }
    } catch (ignoredMalformed: IllegalArgumentException) {
        null
    } catch (ignoredNotUtf8: CharacterCodingException) {
        null
    }

    private fun save(failures: Int) {
        file.toAbsolutePath().parent?.let { java.nio.file.Files.createDirectories(it) }
        val bytes = """{"$KEY":$failures}""".encodeToByteArray()
        var tries = 0
        while (true) {
            try {
                AtomicFiles.write(file, bytes, files)
                return
            } catch (e: IOException) {
                if (!isHeldByAnotherProgram(e)) throw e
                tries++
                if (tries >= SAVE_TRIES) throw AttemptsFileBusy(e)
                sleep(retryDelayMs(tries))
            }
        }
    }

    /**
     * Whether [e] means another program has the counter file (or its `.tmp`) open, so that waiting may help. Any
     * other error is thrown at once: retrying would only make the lock screen wait for nothing.
     */
    private fun isHeldByAnotherProgram(e: IOException): Boolean =
        // Access denied and sharing violation both come as FileSystemException; the reason text is not checked, as
        // it depends on the Windows language. A missing file or folder does not come back by waiting.
        e is FileSystemException && e !is NoSuchFileException

    companion object {
        const val FILE_NAME: String = "attempts.json"
        const val MAX_FILE_BYTES: Int = 1024

        /** Writes tried before [AttemptsFileBusy]: 7 waits of [retryDelayMs], 1.95 s in all. */
        const val SAVE_TRIES: Int = 8
        private const val FIRST_RETRY_DELAY_MS = 50L
        private const val MAX_RETRY_DOUBLINGS = 3 // 50 ms * 2^3 = 400 ms

        /** Wait before try [failedTries] + 1: 50, 100, 200, then 400 ms. */
        fun retryDelayMs(failedTries: Int): Long =
            FIRST_RETRY_DELAY_MS shl (failedTries - 1).coerceIn(0, MAX_RETRY_DOUBLINGS)
        private const val KEY = "failures"
    }
}
