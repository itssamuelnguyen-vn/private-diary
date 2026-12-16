package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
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
 * - `.prev` is read only when the main file is missing or cannot be read/parsed (the decoder throws
 *   [CryptoException.MalformedKeyfile], [CryptoException.UnsupportedKeyfileVersion] or
 *   [CryptoException.KdfParamsOutOfRange]). This class never sees a password, so a wrong password can never lead
 *   to `.prev`.
 * - Files larger than [maxBytes] are unreadable; no allocation follows a declared length.
 * - Every rename goes through [rename]: [FileRename.ATOMIC] by default (unchanged behavior, Android); the Windows
 *   desktop passes a rename that is also durable across a power loss (review 5b #4).
 */
class GuardedFileStore(
    private val directory: File,
    fileName: String,
    private val maxBytes: Int,
    private val rename: FileRename = FileRename.ATOMIC,
) {
    private val main = File(directory, fileName)
    private val previous = File(directory, "$fileName.prev")
    private val temporary = File(directory, "$fileName.tmp")

    fun exists(): Boolean = main.exists() || previous.exists()

    /**
     * Decodes the main file, or `.prev` when the main file is missing or unreadable. Throws
     * [CryptoException.KeyfileNotFound] when there is neither, and the main file's format error when both are bad.
     */
    fun <T> read(decode: (ByteArray) -> T): GuardedRead<T> {
        if (!main.exists()) return readPrevious(decode, mainError = null)
        return try {
            GuardedRead(decodeFile(main, decode), KeyfileSource.MAIN)
        } catch (e: CryptoException) {
            if (!previous.exists() || !isUnreadable(e)) throw e
            readPrevious(decode, mainError = e)
        }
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
            readLimited(main)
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
        file.inputStream().use { input ->
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n < 0) break
                total += n
            }
        }
        return if (total <= maxBytes) buffer.copyOf(total) else null
    }

    private fun isUnreadable(e: CryptoException): Boolean =
        e is CryptoException.MalformedKeyfile ||
            e is CryptoException.UnsupportedKeyfileVersion ||
            e is CryptoException.KdfParamsOutOfRange

    private fun <T> readPrevious(decode: (ByteArray) -> T, mainError: CryptoException?): GuardedRead<T> {
        if (!previous.exists()) throw mainError ?: CryptoException.KeyfileNotFound()
        return try {
            GuardedRead(decodeFile(previous, decode), KeyfileSource.PREVIOUS)
        } catch (e: CryptoException) {
            throw mainError?.apply { addSuppressed(e) } ?: e
        }
    }

    private fun deletePrevious() {
        if (previous.exists() && !previous.delete()) {
            throw CryptoException.KeyfileWriteFailed("Could not delete the .prev keyfile")
        }
        syncDirectory(directory)
    }

    private fun move(from: File, to: File) {
        rename.replace(from, to)
    }
}

/** fsync the directory so renames are durable (Linux/Android). Windows cannot open a directory this way: skip. */
private fun syncDirectory(directory: File) {
    try {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    } catch (ignored: IOException) {
        // No directory fsync on this platform (Windows); the file data itself was fsynced above.
    }
}
