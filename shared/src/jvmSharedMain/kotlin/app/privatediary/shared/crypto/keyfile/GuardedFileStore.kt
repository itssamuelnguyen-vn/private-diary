package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.StandardOpenOption

/** Whether a keyfile was read from the main file or from its `.prev` copy. */
enum class KeyfileSource { MAIN, PREVIOUS }

/** A decoded keyfile and the copy it came from. */
class GuardedRead<T>(val value: T, val source: KeyfileSource)

/**
 * The SPEC 6.2 file rules shared by every keyfile (Android `keyfile.json`, desktop `desktop_keyfile.json`), at the
 * byte level; the caller supplies the codec.
 * - Atomic write: `.tmp` → fsync → old main becomes `.prev` → `.tmp` becomes main → fsync dir. The main file is
 *   then read back; if it matches byte for byte the bytes just written (already test-opened with the new KEK by the
 *   caller), `.prev` is deleted at once.
 * - `.prev` is read only when the main file is missing or its content is bad (too large, or the decoder throws
 *   [CryptoException.MalformedKeyfile], [CryptoException.UnsupportedKeyfileVersion] or
 *   [CryptoException.KdfParamsOutOfRange]). A main file that exists but cannot be read right now (held by another
 *   program, an I/O error) is not a bad file: reading is tried again while it is held, then the error is reported and
 *   `.prev` is left alone, because `.prev` may hold the keyfile of an older password (review 7e-D L1). This class never
 *   sees a password, so a wrong password can never lead to `.prev`.
 * - Files larger than [maxBytes] are unreadable; no allocation follows a declared length.
 * - Every rename goes through [rename]: [FileRename.ATOMIC] by default (unchanged behavior, Android); the Windows
 *   desktop passes a rename that is also durable across a power loss (review 5b #4).
 */
class GuardedFileStore(
    private val directory: File,
    fileName: String,
    private val maxBytes: Int,
    private val rename: FileRename = FileRename.ATOMIC,
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    private val main = File(directory, fileName)
    private val previous = File(directory, "$fileName.prev")
    private val temporary = File(directory, "$fileName.tmp")

    fun exists(): Boolean = main.exists() || previous.exists()

    /**
     * Decodes the main file, or `.prev` when the main file is missing or its content is bad. Throws
     * [CryptoException.KeyfileNotFound] when there is neither, [CryptoException.KeyfileUnavailable] when the main file
     * exists but cannot be read now, and the main file's format error when both are bad.
     */
    fun <T> read(decode: (ByteArray) -> T): GuardedRead<T> {
        if (!main.exists()) return readPrevious(decode, mainError = null)
        val bytes = readMain()
        return try {
            val content = bytes ?: throw CryptoException.MalformedKeyfile("Keyfile too large")
            GuardedRead(decode(content), KeyfileSource.MAIN)
        } catch (e: CryptoException) {
            if (!previous.exists() || !isUnreadable(e)) throw e
            readPrevious(decode, mainError = e)
        }
    }

    /**
     * The main file's bytes, or null if it is too large. A file that cannot be read right now is reported as
     * [CryptoException.KeyfileUnavailable] before any fallback: never `.prev` for it (review 7e-D L1).
     */
    private fun readMain(): ByteArray? = try {
        retryWhileHeld(sleep) { readLimited(main) }
    } catch (e: IOException) {
        throw CryptoException.KeyfileUnavailable(e)
    }

    /** Atomic write of [bytes], read back, then `.prev` deleted. Throws [CryptoException.KeyfileWriteFailed]. */
    fun write(bytes: ByteArray) {
        try {
            FileOutputStream(temporary).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (main.exists()) move(main, previous)
            move(temporary, main)
            syncDirectory(directory)
        } catch (e: IOException) {
            throw CryptoException.KeyfileWriteFailed("Could not write the keyfile", e)
        }
        val readBack = try {
            retryWhileHeld(sleep) { readLimited(main) }
        } catch (expected: IOException) {
            null // reported below, as a file that does not match
        }
        if (readBack == null || !readBack.contentEquals(bytes)) {
            throw CryptoException.KeyfileWriteFailed("Keyfile read-back mismatch; keeping the .prev copy")
        }
        deletePrevious()
    }

    /**
     * Call after a successful unlock with a value read from [source]: for the main file, delete `.prev`; for `.prev`,
     * rename it back to the main file (replacing the missing or broken one).
     */
    fun onUnlockSucceeded(source: KeyfileSource) {
        try {
            when (source) {
                KeyfileSource.MAIN -> deletePrevious()
                KeyfileSource.PREVIOUS -> if (previous.exists()) {
                    move(previous, main)
                    syncDirectory(directory)
                }
            }
        } catch (e: IOException) {
            throw CryptoException.KeyfileWriteFailed("Could not update the keyfile", e)
        }
    }

    /**
     * Deletes every copy, the main file last: cut short, the store still reads as before. Throws
     * [CryptoException.KeyfileWriteFailed] when one cannot be deleted; the main file is then still there.
     */
    fun delete() {
        for (file in listOf(temporary, previous, main)) {
            if (file.exists() && !file.delete()) {
                throw CryptoException.KeyfileWriteFailed("Could not delete the keyfile")
            }
        }
        syncDirectory(directory)
    }

    private fun <T> decodeFile(file: File, decode: (ByteArray) -> T): T {
        val bytes = try {
            readLimited(file)
        } catch (e: IOException) {
            throw CryptoException.MalformedKeyfile("Could not read the keyfile", e)
        } ?: throw CryptoException.MalformedKeyfile("Keyfile too large")
        return decode(bytes)
    }

    /** Reads at most [maxBytes]; null if the file is larger (never allocates by a declared length). */
    private fun readLimited(file: File): ByteArray? {
        if (file.length() > maxBytes) return null
        // InputStream.readNBytes needs Android API 33 (minSdk is 29): read into a fixed buffer by hand.
        val buffer = ByteArray(maxBytes + 1)
        var total = 0
        // NIO, so that a file another program holds is a FileSystemException (java.io would say FileNotFoundException).
        java.nio.file.Files.newInputStream(file.toPath()).use { input ->
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n < 0) break
                total += n
            }
        }
        return if (total <= maxBytes) buffer.copyOf(total) else null
    }

    private fun <T> readPrevious(decode: (ByteArray) -> T, mainError: CryptoException?): GuardedRead<T> {
        if (!previous.exists()) throw mainError ?: CryptoException.KeyfileNotFound()
        return try {
            GuardedRead(decodeFile(previous, decode), KeyfileSource.PREVIOUS)
        } catch (e: CryptoException) {
            throw mainError?.apply { addSuppressed(e) } ?: e
        }
    }

    private fun deletePrevious() {
        try {
            retryWhileHeld(sleep) { java.nio.file.Files.deleteIfExists(previous.toPath()) }
        } catch (e: IOException) {
            throw CryptoException.KeyfileWriteFailed("Could not delete the .prev keyfile", e)
        }
        syncDirectory(directory)
    }

    private fun move(from: File, to: File) {
        rename.replace(from, to)
    }
}

/** A content error of the main file that lets the read fall back to `.prev`. */
private fun isUnreadable(e: CryptoException): Boolean =
    e is CryptoException.MalformedKeyfile ||
        e is CryptoException.UnsupportedKeyfileVersion ||
        e is CryptoException.KdfParamsOutOfRange

/** fsync the directory so renames are durable (Linux/Android). Windows cannot open a directory this way: skip. */
private fun syncDirectory(directory: File) {
    try {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    } catch (ignored: IOException) {
        // No directory fsync on this platform (Windows); the file data itself was fsynced above.
    }
}

/** Tries before the error of a held file is thrown: 7 waits, 1.95 s in all, like the desktop attempt counter. */
internal const val HELD_FILE_TRIES: Int = 8
private const val FIRST_HELD_WAIT_MS = 50L
private const val MAX_HELD_WAIT_DOUBLINGS = 3 // 50 ms * 2^3 = 400 ms

/**
 * Runs [block], again after a wait while it fails because another program holds the file (Windows: access denied or
 * sharing violation, both a `FileSystemException`; review 7e-D L1). A missing file and any other error are thrown at
 * once; after the last try the error is thrown.
 */
internal fun <T> retryWhileHeld(sleep: (Long) -> Unit, block: () -> T): T {
    var tries = 0
    while (true) {
        try {
            return block()
        } catch (e: FileSystemException) {
            if (e is NoSuchFileException) throw e
            tries++
            if (tries >= HELD_FILE_TRIES) throw e
            sleep(FIRST_HELD_WAIT_MS shl (tries - 1).coerceAtMost(MAX_HELD_WAIT_DOUBLINGS))
        }
    }
}
