package app.privatediary.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One attachment of the manifest: what the phone needs to build the `attachments` row, plus [sha256] (hex, of the
 * plaintext) and [size] to check `attachments/<id>`. The phone makes a new file key and file name on import.
 */
@Serializable
data class PackageAttachmentInfo(
    val id: String,
    @SerialName("item_id") val itemId: String,
    val kind: String,
    val mime: String,
    val size: Long,
    val sha256: String,
    val width: Int? = null,
    val height: Int? = null,
    val position: Int = 0,
    @SerialName("created_at") val createdAt: Long,
)
