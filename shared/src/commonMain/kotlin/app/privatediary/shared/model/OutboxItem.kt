package app.privatediary.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Content of a `.pdpkg` transfer package (SPEC 5.3, 5.4): the "Ready" drafts of the desktop outbox, independent of
 * Room. Field names follow SPEC 3.2. Not sent (the phone sets them on import): is_deleted, deleted_at, word_count,
 * origin (always 'desktop'), origin_device, version. toString() never prints diary content (CLAUDE.md).
 */

/**
 * One line of `items.jsonl`: one draft. [itemId] becomes `entries.id` on the phone, so sending again is safe. It is
 * chosen by the sender: importing only ADDS entries and skips an [itemId] that already exists, never overwriting it
 * (SPEC 5.4), so a package cannot replace an entry whose id someone knows.
 */
@Serializable
data class OutboxItem(
    @SerialName("item_id") val itemId: String,
    @SerialName("entry_date") val entryDate: String,
    @SerialName("tz_offset_min") val tzOffsetMin: Int,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    val title: String = "",
    val body: String = "",
    val mood: Int? = null,
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    /** Tag NAMES, free text: the phone matches them to its tags by name, ignoring case (SPEC 5.2). */
    @Serializable(with = RawTags::class) val tags: List<String> = emptyList(),
    @Serializable(with = RawAttachmentIds::class)
    @SerialName("attachment_ids") val attachmentIds: List<String> = emptyList(),
) {
    override fun toString() = "OutboxItem(itemId=$itemId)"

    companion object {
        /** SPEC 5.4: the most tags (as written, before they are merged) and the most images of one item. */
        const val MAX_RAW_LIST = 1_000
        const val TAGS = "tags"
        const val ATTACHMENTS = "attachments"
    }
}
