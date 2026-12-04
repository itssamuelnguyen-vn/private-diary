package app.privatediary.shared.transfer

/**
 * Result of [PackageReader.verify]: what the package holds, the [preview] to show for confirmation (SPEC 5.4: one
 * line per item, in package order), and the [key] for the second pass, which runs only after the user confirmed.
 * Security: [close] (or closing [key]) wipes PK; the caller closes it once the import is done or abandoned.
 */
class VerifiedPackage(
    val summary: PackageSummary,
    val preview: List<PackageItemPreview>,
    val key: PackageKey,
) : AutoCloseable {
    override fun close() = key.close()

    override fun toString() = "VerifiedPackage(summary=$summary, key=***)"
}
