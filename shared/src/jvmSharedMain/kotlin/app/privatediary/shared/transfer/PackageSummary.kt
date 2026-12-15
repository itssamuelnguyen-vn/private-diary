package app.privatediary.shared.transfer

/**
 * What [PackageReader.verify] and [PackageReader.read] report, for the confirmation list (SPEC 5.4). Dates are
 * 'YYYY-MM-DD', null for an empty package.
 *
 * Security: [deviceId] is a label the SENDER wrote into the manifest, not authenticated. Anyone with the phone's
 * public key can make a `device` package carrying the id of a paired laptop (crypto_box_seal does not authenticate
 * the sender, SPEC 5.4). Never present it as proof of who sent the package.
 */
data class PackageSummary(
    val items: Int,
    val attachments: Int,
    val firstDate: String?,
    val lastDate: String?,
    val createdAt: Long,
    val deviceId: String,
    /** Sum of the image sizes the manifest declares (checked against the bytes read). */
    val attachmentBytes: Long = 0,
    /** Bytes of the item lines (`items.jsonl`) read, an upper bound of the text an import stores. */
    val itemBytes: Long = 0,
)
