package app.privatediary.shared.transfer

/**
 * What [PackageReader.verify] and [PackageReader.read] report, for the confirmation list (SPEC 5.4). Dates are
 * 'YYYY-MM-DD', null for an empty package. [deviceId] is the desktop's id from the encrypted manifest.
 */
data class PackageSummary(
    val items: Int,
    val attachments: Int,
    val firstDate: String?,
    val lastDate: String?,
    val createdAt: Long,
    val deviceId: String,
)
