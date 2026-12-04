package app.privatediary.shared.backup

/** Throws [error] unless [condition] holds (like `require`, with a backup error). */
internal inline fun ensure(condition: Boolean, error: () -> BackupException) {
    if (!condition) throw error()
}

/** Why a backup cannot be written or read. Messages never contain diary content or key material. */
sealed class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotABackup : BackupException("Not a backup file of this app")

    class NewerVersion(val version: Int) : BackupException("File from a newer version of the app")

    class HeaderTooLarge : BackupException("Backup header too large")

    class MalformedHeader(reason: String, cause: Throwable? = null) : BackupException(reason, cause)

    /** Argon2id parameters outside SPEC 6.1 limits: rejected before any key derivation. */
    class UnsafeKdfParams(cause: Throwable? = null) : BackupException("Unsafe key derivation parameters", cause)

    class WrongPassword : BackupException("Wrong password")

    class WrongRecoveryKey : BackupException("Wrong recovery key")

    /** Authentication failed, truncated (no TAG_FINAL), bytes after the final chunk, or reordered chunks. */
    class Corrupted(reason: String, cause: Throwable? = null) : BackupException(reason, cause)

    /** A name outside SPEC 7.1, an unsafe path, a duplicate, or a misplaced manifest. */
    class BadArchive(reason: String) : BackupException(reason)

    /** Over a SPEC 7.1 size or count limit (zip bomb guard). */
    class TooLarge(what: String) : BackupException("Too large: $what")

    class AttachmentMismatch(val id: String) : BackupException("Attachment does not match the manifest")

    class ManifestMismatch(reason: String) : BackupException(reason)

    /** The file given to [BackupReader.read] is not the one [BackupReader.verify] checked. */
    class ChangedBetweenPasses : BackupException("The backup file changed after it was verified")
}
