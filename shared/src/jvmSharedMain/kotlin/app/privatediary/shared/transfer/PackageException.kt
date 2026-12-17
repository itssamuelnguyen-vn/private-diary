package app.privatediary.shared.transfer

import app.privatediary.shared.container.ContainerErrors

/** The package's exceptions for the failures the shared envelope and archive code detect. */
internal object PackageErrors : ContainerErrors {
    override fun notThisFormat() = PackageException.NotAPackage()

    override fun newerVersion(version: Int) = PackageException.NewerVersion(version)

    override fun headerTooLarge() = PackageException.HeaderTooLarge()

    override fun corrupted(reason: String, cause: Throwable?) = PackageException.Corrupted(reason, cause)

    override fun badArchive(reason: String, cause: Throwable?) = PackageException.BadArchive(reason, cause)

    override fun tooLarge(what: String) = PackageException.TooLarge(what)
}

/** Why a package cannot be written or read. Messages never contain diary content or key material. */
sealed class PackageException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotAPackage : PackageException("Not a transfer package of this app")

    class NewerVersion(val version: Int) : PackageException("File from a newer version of the app")

    class HeaderTooLarge : PackageException("Package header too large")

    class MalformedHeader(reason: String, cause: Throwable? = null) : PackageException(reason, cause)

    /** Argon2id parameters outside SPEC 6.1 limits: rejected before any key derivation. */
    class UnsafeKdfParams(cause: Throwable? = null) : PackageException("Unsafe key derivation parameters", cause)

    class WrongPassword : PackageException("Wrong transfer password")

    /** Sealed to another phone's key (or modified). */
    class NotForThisDevice : PackageException("Package not sent to this phone")

    /** A password given for a package sealed to a phone, or the other way round. Checked before any KDF. */
    class WrongSecretKind : PackageException("The package is opened another way")

    /** Authentication failed, truncated (no TAG_FINAL), bytes after the final chunk, or reordered chunks. */
    class Corrupted(reason: String, cause: Throwable? = null) : PackageException(reason, cause)

    /** A name outside SPEC 5.4, an unsafe path, a duplicate, a missing file, or a misplaced manifest. */
    class BadArchive(reason: String, cause: Throwable? = null) : PackageException(reason, cause)

    /**
     * Over a size or count limit (zip bomb guard). [what] names the limit: "archive", "manifest", "items", "item" (one
     * line), "attachment" (bytes read), "declared attachment" (size in the manifest), "attachments" (count),
     * "images of one item" (count), "files", "declared total", "nesting" (of the JSON).
     */
    class TooLarge(val what: String) : PackageException("Too large: $what")

    class AttachmentMismatch(val id: String) : PackageException("Attachment does not match the manifest")

    class ManifestMismatch(reason: String) : PackageException(reason)

    /** An item that cannot become an entry: id, date, mood or tag name. */
    class InvalidItem(reason: String) : PackageException(reason)

    /** Too many tags [inOneItem], or too many different ones in the whole package ([PackageLimits]). */
    class TooManyTags(val inOneItem: Boolean) : PackageException("Too many tags")

    /** The file given to [PackageReader.read] is not the one [PackageReader.verify] checked. */
    class ChangedBetweenPasses : PackageException("The package changed after it was verified")
}
