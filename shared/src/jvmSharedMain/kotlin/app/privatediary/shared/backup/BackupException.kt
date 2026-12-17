package app.privatediary.shared.backup

import app.privatediary.shared.container.ContainerErrors

/** Throws [error] unless [condition] holds (like `require`, with a backup error). */
internal inline fun ensure(condition: Boolean, error: () -> BackupException) {
    if (!condition) throw error()
}

/** The backup's exceptions for the failures the shared envelope and archive code detect. */
internal object BackupErrors : ContainerErrors {
    override fun notThisFormat() = BackupException.NotABackup()

    override fun newerVersion(version: Int) = BackupException.NewerVersion(version)

    override fun headerTooLarge() = BackupException.HeaderTooLarge()

    override fun corrupted(reason: String, cause: Throwable?) = BackupException.Corrupted(reason, cause)

    override fun badArchive(reason: String, cause: Throwable?) = BackupException.BadArchive(reason, cause)

    override fun tooLarge(what: String) = BackupException.TooLarge(what)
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
    class BadArchive(reason: String, cause: Throwable? = null) : BackupException(reason, cause)

    /**
     * Over a SPEC 7.1 size or count limit (zip bomb guard). [what] names the limit: "archive", "manifest", "tags",
     * "templates", "settings", "entries", "entry" (one line), "attachment" (bytes read), "declared attachment" (size in
     * the manifest), "declared total", "attachments" (count), "files", "tags of one entry", "images of one entry",
     * "entry count", "nesting" (of the JSON).
     */
    class TooLarge(val what: String) : BackupException("Too large: $what")

    class AttachmentMismatch(val id: String) : BackupException("Attachment does not match the manifest")

    class ManifestMismatch(reason: String) : BackupException(reason)

    /** Content a restore cannot write into the schema (SPEC 3.2): an id, date, mood, origin, tag or template. */
    open class InvalidContent(reason: String) : BackupException(reason)

    /**
     * A tag name over the length a backup takes (SPEC 7.1). The id only, never the name: the app looks the name up to
     * tell the user which tag to rename.
     */
    class TagTooLong(val tagId: String) : InvalidContent("Tag too long")

    /** The file given to [BackupReader.read] is not the one [BackupReader.verify] checked. */
    class ChangedBetweenPasses : BackupException("The backup file changed after it was verified")
}
