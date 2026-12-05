package app.privatediary.desktop.security

import app.privatediary.shared.crypto.keyfile.FileRename
import app.privatediary.shared.crypto.keyfile.GuardedFileStore
import app.privatediary.shared.crypto.keyfile.GuardedRead
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import java.io.File
import java.io.IOException

/** The main keyfile was written by a newer version of the app (its `v` is higher): update the app. */
class KeyfileFromNewerAppException : Exception("Keyfile from a newer version of the app")

/**
 * desktop_keyfile.json in the data directory, with the Android rules (SPEC 6.2, through the shared
 * [GuardedFileStore]): atomic write with read-back; `.prev` only when the main file is missing or unreadable. This
 * class never sees a password, so a wrong password can never lead to `.prev`.
 *
 * One desktop difference (SPEC 6.5, review 5b #6): a main file from a newer app version (`v` above
 * [DesktopKeyfileCodec.VERSION]) is reported with [KeyfileFromNewerAppException] and `.prev` is neither read nor
 * renamed over it, so running an older app never brings back an older keyfile or destroys the newer one.
 *
 * Renames go through [rename] (on Windows: durable across a power loss, review 5b #4).
 */
class DesktopKeyfileStore(directory: File, rename: FileRename = FileRename.ATOMIC) {
    private val main = File(directory, DesktopKeyfileCodec.FILE_NAME)
    private val files =
        GuardedFileStore(directory, DesktopKeyfileCodec.FILE_NAME, DesktopKeyfileCodec.MAX_BYTES, rename)

    fun exists(): Boolean = files.exists()

    /**
     * Throws [KeyfileFromNewerAppException], `CryptoException.KeyfileNotFound`, or the main file's format error when
     * both copies are bad.
     */
    fun read(): GuardedRead<DesktopKeyfile> {
        if (mainIsFromNewerApp()) throw KeyfileFromNewerAppException()
        return files.read(DesktopKeyfileCodec::decode)
    }

    /** Throws `CryptoException.KeyfileWriteFailed`. */
    fun write(keyfile: DesktopKeyfile) = files.write(DesktopKeyfileCodec.encode(keyfile))

    /** After a successful unlock with a keyfile read from [source]: delete `.prev`, or promote it to the main file. */
    fun onUnlockSucceeded(source: KeyfileSource) = files.onUnlockSucceeded(source)

    /** Reads only the main file's declared `v`; any read or parse problem leaves the usual `.prev` rules. */
    private fun mainIsFromNewerApp(): Boolean {
        val bytes = try {
            AtomicFiles.readBounded(main.toPath(), DesktopKeyfileCodec.MAX_BYTES)
        } catch (expected: IOException) {
            null
        }
        val version = bytes?.let(DesktopKeyfileCodec::declaredVersion) ?: return false
        return version > DesktopKeyfileCodec.VERSION
    }
}
