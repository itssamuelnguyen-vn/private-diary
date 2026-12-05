package app.privatediary.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// SPEC 3.2, schema version 2 (version 1 plus the timeline index). Column names, types, defaults and index names follow
// the SPEC exactly. Every table keeps its implicit rowid (no WITHOUT ROWID): entries_fts uses entries.rowid (SPEC
// 3.3). Two indexes are added on foreign key columns (entry_tags.tag_id, attachments.entry_id) so that ON DELETE
// CASCADE does not scan the table.

@Entity(
    tableName = "entries",
    indices = [
        Index(value = ["entry_date"], name = "idx_entries_date"),
        Index(value = ["updated_at"], name = "idx_entries_updated"),
        // Schema 2: the timeline order (SPEC 4.3, 10.4), so a page is read in index order instead of sorting every
        // entry. It replaces idx_entries_deleted (is_deleted is its first column).
        Index(
            value = ["is_deleted", "entry_date", "created_at", "id"],
            orders = [Index.Order.ASC, Index.Order.DESC, Index.Order.DESC, Index.Order.DESC],
            name = "idx_entries_timeline",
        ),
    ],
)
data class EntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entry_date") val entryDate: String,
    @ColumnInfo(name = "tz_offset_min") val tzOffsetMin: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "title", defaultValue = "''") val title: String = "",
    @ColumnInfo(name = "body", defaultValue = "''") val body: String = "",
    @ColumnInfo(name = "mood") val mood: Int? = null,
    @ColumnInfo(name = "is_favorite", defaultValue = "0") val isFavorite: Boolean = false,
    @ColumnInfo(name = "is_deleted", defaultValue = "0") val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "word_count", defaultValue = "0") val wordCount: Int = 0,
    @ColumnInfo(name = "origin") val origin: String,
    @ColumnInfo(name = "origin_device") val originDevice: String? = null,
    @ColumnInfo(name = "version", defaultValue = "1") val version: Int = 1,
) {
    // The content is never printed (CLAUDE.md: no title or body in logs, also via toString).
    override fun toString() = "EntryEntity(id=$id)"
}

@Entity(
    tableName = "tags",
    indices = [Index(value = ["name"], name = "idx_tags_name", unique = true)],
)
data class TagEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "name", collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(name = "color") val color: Int? = null,
) {
    override fun toString() = "TagEntity(id=$id)"
}

@Entity(
    tableName = "entry_tags",
    primaryKeys = ["entry_id", "tag_id"],
    foreignKeys = [
        ForeignKey(EntryEntity::class, ["id"], ["entry_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["tag_id"], name = "idx_entry_tags_tag")],
)
data class EntryTagEntity(
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)

/** Not a data class: [fileKey] is a secret byte array (no structural equals/toString on it). */
@Entity(
    tableName = "attachments",
    foreignKeys = [ForeignKey(EntryEntity::class, ["id"], ["entry_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["entry_id"], name = "idx_attachments_entry")],
)
class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "mime") val mime: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "file_key", typeAffinity = ColumnInfo.BLOB) val fileKey: ByteArray,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "width") val width: Int?,
    @ColumnInfo(name = "height") val height: Int?,
    @ColumnInfo(name = "sha256") val sha256: String,
    @ColumnInfo(name = "position", defaultValue = "0") val position: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "body") val body: String,
    @ColumnInfo(name = "position") val position: Int,
) {
    override fun toString() = "TemplateEntity(id=$id)"
}

@Entity(tableName = "settings_secure")
data class SecureSettingEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
) {
    override fun toString() = "SecureSettingEntity(key=$key)"
}

/** Not a data class: [staticPubkey] is a byte array. */
@Entity(tableName = "sync_peers")
class SyncPeerEntity(
    @PrimaryKey @ColumnInfo(name = "peer_id") val peerId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "static_pubkey", typeAffinity = ColumnInfo.BLOB) val staticPubkey: ByteArray,
    @ColumnInfo(name = "paired_at") val pairedAt: Long,
    @ColumnInfo(name = "last_host") val lastHost: String?,
    @ColumnInfo(name = "last_port") val lastPort: Int?,
    @ColumnInfo(name = "last_sync_at") val lastSyncAt: Long?,
)

@Entity(tableName = "received_items")
data class ReceivedItemEntity(
    @PrimaryKey @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "peer_id") val peerId: String,
    @ColumnInfo(name = "received_at") val receivedAt: Long,
)
