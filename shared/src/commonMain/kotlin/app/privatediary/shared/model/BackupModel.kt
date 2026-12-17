package app.privatediary.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Backup content (SPEC 7.1), independent of Room. Field names follow SPEC 3.2. Never in a backup: the device's
 * X25519 keys, paired laptops (sync_peers), received_items, the keyfile, attachment file keys or file names.
 * toString() never prints diary content (CLAUDE.md: no title, body or tag in logs).
 */

/** One line of `entries.jsonl`. */
@Serializable
data class BackupEntry(
    val id: String,
    @SerialName("entry_date") val entryDate: String,
    @SerialName("tz_offset_min") val tzOffsetMin: Int,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    val title: String = "",
    val body: String = "",
    val mood: Int? = null,
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("deleted_at") val deletedAt: Long? = null,
    @SerialName("word_count") val wordCount: Int = 0,
    val origin: String,
    @SerialName("origin_device") val originDevice: String? = null,
    val version: Int = 1,
    @Serializable(with = EntryTagIds::class)
    @SerialName("tag_ids") val tagIds: List<String> = emptyList(),
    @Serializable(with = EntryAttachmentIds::class)
    @SerialName("attachment_ids") val attachmentIds: List<String> = emptyList(),
) {
    override fun toString() = "BackupEntry(id=$id)"

    companion object {
        /** SPEC 7.1: the most tags and the most images of one entry. Far more than anyone adds by hand. */
        const val MAX_LIST = 10_000
        const val TAGS = "tags of one entry"
        const val IMAGES = "images of one entry"
    }
}

/** `tags.json` holds a list of these. */
@Serializable
data class BackupTag(val id: String, val name: String, val color: Int? = null) {
    override fun toString() = "BackupTag(id=$id)"
}

/** `templates.json` holds a list of these. */
@Serializable
data class BackupTemplate(val id: String, val name: String, val body: String, val position: Int) {
    override fun toString() = "BackupTemplate(id=$id)"
}

/**
 * `settings.json`: display and writing settings only; never keys or paired devices (SPEC 7.1). The allowed keys and
 * values are `BackupSettingKeys` (jvmShared): the writer refuses others, the reader drops them.
 */
@Serializable
data class BackupSettings(val values: Map<String, String> = emptyMap())

/**
 * One attachment of the manifest: what restoring needs to rebuild the `attachments` row, plus [sha256] (hex, of
 * the plaintext) and [size] to check `attachments/<id>`. A new file key and file name are made on restore.
 */
@Serializable
data class BackupAttachmentInfo(
    val id: String,
    @SerialName("entry_id") val entryId: String,
    val kind: String,
    val mime: String,
    val size: Long,
    val sha256: String,
    val width: Int? = null,
    val height: Int? = null,
    val position: Int = 0,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
data class BackupCounts(val entries: Int, val tags: Int, val templates: Int, val attachments: Int)

/** `manifest.json` (SPEC 7.1). Always the first file of the archive. */
@Serializable
data class BackupManifest(
    val format: Int = FORMAT,
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("app_version") val appVersion: String,
    @SerialName("created_at") val createdAt: Long,
    val counts: BackupCounts,
    val attachments: List<BackupAttachmentInfo>,
) {
    companion object {
        const val FORMAT = 1
    }
}
