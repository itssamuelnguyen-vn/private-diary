package app.privatediary.desktop.security

import app.privatediary.shared.crypto.keyfile.GuardedFileStore
import app.privatediary.shared.crypto.keyfile.GuardedRead
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import java.io.File

/**
 * desktop_keyfile.json in the data directory, with exactly the Android rules (SPEC 6.2, through the shared
 * [GuardedFileStore]): atomic write with read-back; `.prev` only when the main file is missing or unreadable. This
 * class never sees a password, so a wrong password can never lead to `.prev`.
 */
class DesktopKeyfileStore(directory: File) {
    private val files = GuardedFileStore(directory, DesktopKeyfileCodec.FILE_NAME, DesktopKeyfileCodec.MAX_BYTES)

    fun exists(): Boolean = files.exists()

    /** Throws `CryptoException.KeyfileNotFound`, or the main file's format error when both copies are bad. */
    fun read(): GuardedRead<DesktopKeyfile> = files.read(DesktopKeyfileCodec::decode)

    /** Throws `CryptoException.KeyfileWriteFailed`. */
    fun write(keyfile: DesktopKeyfile) = files.write(DesktopKeyfileCodec.encode(keyfile))

    /** After a successful unlock with a keyfile read from [source]: delete `.prev`, or promote it to the main file. */
    fun onUnlockSucceeded(source: KeyfileSource) = files.onUnlockSucceeded(source)
}
