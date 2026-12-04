package app.privatediary.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `manifest.json`, always the first file of the archive. [deviceId] is the desktop app's device id: inside the
 * encrypted stream only, never in the header (SPEC 5.4).
 */
@Serializable
data class PackageManifest(
    val format: Int = FORMAT,
    @SerialName("app_version") val appVersion: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("device_id") val deviceId: String,
    val counts: PackageCounts,
    val attachments: List<PackageAttachmentInfo>,
) {
    companion object {
        const val FORMAT = 1
    }
}
