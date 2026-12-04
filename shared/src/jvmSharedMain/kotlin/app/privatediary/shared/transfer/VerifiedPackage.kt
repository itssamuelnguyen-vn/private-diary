package app.privatediary.shared.transfer

/** Result of [PackageReader.verify]: what the package holds, and the [key] for the second pass (caller closes it). */
class VerifiedPackage(val summary: PackageSummary, val key: PackageKey)
