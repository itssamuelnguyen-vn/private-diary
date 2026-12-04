package app.privatediary.desktop.security

import java.io.IOException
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
 */
class FailedAttempts(
    private val file: Path,
    private val clock: MonotonicClock,
    private val files: FileOps = FileOps.SYSTEM,
    private val keyfileExists: () -> Boolean = { false },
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
     * [Gate.Proceed]. Throws `IOException` if the count cannot be written: the caller must not run the KDF then.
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

    /** After a successful unlock, and at setup before the keyfile: the count is 0 on disk. Throws `IOException`. */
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
        AtomicFiles.write(file, """{"$KEY":$failures}""".encodeToByteArray(), files)
    }

    companion object {
        const val FILE_NAME: String = "attempts.json"
        const val MAX_FILE_BYTES: Int = 1024
        private const val KEY = "failures"
    }
}
