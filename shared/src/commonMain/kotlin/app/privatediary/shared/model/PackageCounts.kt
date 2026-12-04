package app.privatediary.shared.model

import kotlinx.serialization.Serializable

/** Counts of the manifest; they must equal what the archive really holds. */
@Serializable
data class PackageCounts(val items: Int, val attachments: Int)
