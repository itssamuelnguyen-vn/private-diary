package app.privatediary.desktop.security

import app.privatediary.shared.crypto.keyfile.FileRename
import app.privatediary.shared.crypto.keyfile.GuardedFileStore
import app.privatediary.shared.crypto.keyfile.GuardedRead
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import java.io.File

/** The main keyfile was written by a newer version of the app (its `v` is higher): update the app. */
class KeyfileFromNewerAppException : Exception("Keyfile from a newer version of the app")

/**
 * desktop_keyfile.json in the data directory, with the Android rules (SPEC 6.2, through the shared
 * [GuardedFileStore]): atomic write with read-back; `.prev` only when the main file is missing or its content is bad,
 * never when it exists but cannot be read now (`CryptoException.KeyfileUnavailable`, review 7e-D). This class never
 * sees a password, so a wrong password can never lead to `.prev`.
 *
 * One desktop difference (SPEC 6.5, review 5b #6): a main file from a newer app version (`v` above
 * [DesktopKeyfileCodec.VERSION]) is reported with [KeyfileFromNewerAppException] and `.prev` is neither read nor
 * renamed over it, so running an older app never brings back an older keyfile or destroys the newer one. The version
 * is read from the same bytes that are decoded (review 7e-D: a separate read could see a held file and let the
 * newer keyfile fall back to `.prev`).
 *
 * Renames go through [rename] (on Windows: durable across a power loss, review 5b #4).
 */
class DesktopKeyfileStore(directory: File, rename: FileRename = FileRename.ATOMIC) {
    private val files =
        GuardedFileStore(directory, DesktopKeyfileCodec.FILE_NAME, DesktopKeyfileCodec.MAX_BYTES, rename)

    fun exists(): Boolean = files.exists()

    /**
     * Throws [KeyfileFromNewerAppException], `CryptoException.KeyfileNotFound`, `CryptoException.KeyfileUnavailable`
     * (the main file exists but cannot be read now), or the main file's format error when both copies are bad.
     */
    fun read(): GuardedRead<DesktopKeyfile> = files.read { bytes ->
        // Not a CryptoException: GuardedFileStore never falls back to .prev for it.
        val version = DesktopKeyfileCodec.declaredVersion(bytes)
        if (version != null && version > DesktopKeyfileCodec.VERSION) throw KeyfileFromNewerAppException()
        DesktopKeyfileCodec.decode(bytes)
    }

    /** Throws `CryptoException.KeyfileWriteFailed`. */
    fun write(keyfile: DesktopKeyfile) = files.write(DesktopKeyfileCodec.encode(keyfile))

    /** After a successful unlock with a keyfile read from [source]: delete `.prev`, or promote it to the main file. */
    fun onUnlockSucceeded(source: KeyfileSource) = files.onUnlockSucceeded(source)
}
