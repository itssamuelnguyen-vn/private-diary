package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Whether a keyfile was read from the main file or from `keyfile.json.prev`. */
enum class KeyfileSource { MAIN, PREVIOUS }

class LoadedKeyfile(val keyfile: Keyfile, val source: KeyfileSource)

/**
 * Stores keyfile.json in [directory] (on Android: `noBackupFilesDir`), following SPEC 6.2:
 * - Atomic write: `.tmp` → fsync → old `keyfile.json` becomes `.prev` → `.tmp` becomes `keyfile.json` → fsync dir.
 *   It is then read back; if it matches byte for byte the version just written (already test-opened with the new
 *   KEK), `.prev` is deleted at once.
 * - `.prev` is read only when `keyfile.json` is missing or cannot be read/parsed. This class never sees a
 *   password, so a wrong password can never lead to `.prev`.
 */
class KeyfileStore(private val directory: File) {
    private val main = File(directory, FILE_NAME)
    private val previous = File(directory, "$FILE_NAME.prev")
    private val temporary = File(directory, "$FILE_NAME.tmp")

    fun exists(): Boolean = main.exists() || previous.exists()

    /** Throws [CryptoException.KeyfileNotFound] when there is no keyfile, a format error when both copies are bad. */
    fun read(): LoadedKeyfile {
        if (!main.exists()) return readPrevious(mainError = null)
        return try {
            LoadedKeyfile(decodeFile(main), KeyfileSource.MAIN)
        } catch (e: CryptoException) {
            if (!previous.exists() || !isUnreadable(e)) throw e
            readPrevious(mainError = e)
        }
    }

    fun write(keyfile: Keyfile) {
        val bytes = KeyfileCodec.encode(keyfile)
        try {
            FileOutputStream(temporary).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (main.exists()) move(main, previous)
            move(temporary, main)
            syncDirectory()
        } catch (e: IOException) {
            throw CryptoException.KeyfileWriteFailed("Could not write the keyfile", e)
        }
        val readBack = readLimited(main)
        if (readBack == null || !readBack.contentEquals(bytes)) {
            throw CryptoException.KeyfileWriteFailed("Keyfile read-back mismatch; keeping keyfile.json.prev")
        }
        deletePrevious()
    }

    /**
     * Call after a successful unlock with [loaded]: for the main file, delete `.prev`; for `.prev`, rename it back to
     * `keyfile.json` (replacing the missing or broken main file).
     */
    fun onUnlockSucceeded(loaded: LoadedKeyfile) {
        try {
            when (loaded.source) {
                KeyfileSource.MAIN -> deletePrevious()
                KeyfileSource.PREVIOUS -> if (previous.exists()) {
                    move(previous, main)
                    syncDirectory()
                }
            }
        } catch (e: IOException) {
            throw CryptoException.KeyfileWriteFailed("Could not update the keyfile", e)
        }
    }

    private fun decodeFile(file: File): Keyfile {
        val bytes = try {
            readLimited(file)
        } catch (e: IOException) {
            throw CryptoException.MalformedKeyfile("Could not read the keyfile", e)
        } ?: throw CryptoException.MalformedKeyfile("Keyfile too large")
        return KeyfileCodec.decode(bytes)
    }

    /** Reads at most [KeyfileCodec.MAX_BYTES]; null if the file is larger (never allocates by a declared length). */
    private fun readLimited(file: File): ByteArray? {
        if (file.length() > KeyfileCodec.MAX_BYTES) return null
        // InputStream.readNBytes needs Android API 33 (minSdk is 29): read into a fixed buffer by hand.
        val buffer = ByteArray(KeyfileCodec.MAX_BYTES + 1)
        var total = 0
        file.inputStream().use { input ->
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n < 0) break
                total += n
            }
        }
        return if (total <= KeyfileCodec.MAX_BYTES) buffer.copyOf(total) else null
    }

    private fun isUnreadable(e: CryptoException): Boolean =
        e is CryptoException.MalformedKeyfile ||
            e is CryptoException.UnsupportedKeyfileVersion ||
            e is CryptoException.KdfParamsOutOfRange

    private fun readPrevious(mainError: CryptoException?): LoadedKeyfile {
        if (!previous.exists()) throw mainError ?: CryptoException.KeyfileNotFound()
        return try {
            LoadedKeyfile(decodeFile(previous), KeyfileSource.PREVIOUS)
        } catch (e: CryptoException) {
            throw mainError?.apply { addSuppressed(e) } ?: e
        }
    }

    private fun deletePrevious() {
        if (previous.exists() && !previous.delete()) {
            throw CryptoException.KeyfileWriteFailed("Could not delete keyfile.json.prev")
        }
        syncDirectory()
    }

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** fsync the directory so renames are durable (Linux/Android). Windows cannot open a directory this way: skip. */
    private fun syncDirectory() {
        try {
            FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (ignored: IOException) {
            // No directory fsync on this platform (Windows); the file data itself was fsynced above.
        }
    }

    companion object {
        const val FILE_NAME = "keyfile.json"
    }
}
