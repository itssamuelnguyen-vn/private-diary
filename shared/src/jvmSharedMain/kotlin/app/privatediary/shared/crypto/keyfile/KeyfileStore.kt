package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File

class LoadedKeyfile(val keyfile: Keyfile, val source: KeyfileSource)

/**
 * Stores keyfile.json in [directory] (on Android: `noBackupFilesDir`), following SPEC 6.2 through
 * [GuardedFileStore]:
 * - Atomic write: `.tmp` → fsync → old `keyfile.json` becomes `.prev` → `.tmp` becomes `keyfile.json` → fsync dir.
 *   It is then read back; if it matches byte for byte the version just written (already test-opened with the new
 *   KEK), `.prev` is deleted at once.
 * - `.prev` is read only when `keyfile.json` is missing or its content is bad (too large, cannot be parsed); never
 *   when it exists but cannot be read now (`CryptoException.KeyfileUnavailable`, review 7e-D). This class never sees a
 *   password, so a wrong password can never lead to `.prev`.
 */
class KeyfileStore(directory: File) {
    private val files = GuardedFileStore(directory, FILE_NAME, KeyfileCodec.MAX_BYTES)

    fun exists(): Boolean = files.exists()

    /** Throws [CryptoException.KeyfileNotFound] when there is no keyfile, a format error when both copies are bad. */
    fun read(): LoadedKeyfile = files.read(KeyfileCodec::decode).let { LoadedKeyfile(it.value, it.source) }

    fun write(keyfile: Keyfile) = files.write(KeyfileCodec.encode(keyfile))

    /**
     * Call after a successful unlock with [loaded]: for the main file, delete `.prev`; for `.prev`, rename it back to
     * `keyfile.json` (replacing the missing or broken main file).
     */
    fun onUnlockSucceeded(loaded: LoadedKeyfile) = files.onUnlockSucceeded(loaded.source)

    /** SPEC 4.15 "delete all data": after it nothing opens the diary any more. See [GuardedFileStore.delete]. */
    fun delete() = files.delete()

    companion object {
        const val FILE_NAME = "keyfile.json"
    }
}
