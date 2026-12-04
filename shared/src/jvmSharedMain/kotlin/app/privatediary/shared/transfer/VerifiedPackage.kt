package app.privatediary.shared.transfer

/**
 * Result of [PackageReader.verify]: what the package holds, and the [key] for the second pass. Security: [close] (or
 * closing [key]) wipes PK; the caller closes it once the import is done or abandoned.
 */
class VerifiedPackage(val summary: PackageSummary, val key: PackageKey) : AutoCloseable {
    override fun close() = key.close()

    override fun toString() = "VerifiedPackage(summary=$summary, key=***)"
}
