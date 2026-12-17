package app.privatediary.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

/** A photo as screens list it (SPEC 3.2): no key, no file name. */
data class PhotoRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "mime") val mime: String,
    @ColumnInfo(name = "width") val width: Int?,
    @ColumnInfo(name = "height") val height: Int?,
    @ColumnInfo(name = "position") val position: Int,
)

/** The file of a photo and its key. Not a data class: [fileKey] is a secret (no structural toString on it). */
class PhotoFileRow(
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "file_key", typeAffinity = ColumnInfo.BLOB) val fileKey: ByteArray,
)

/** Where a photo belongs and its file name: what removing it needs. */
data class PhotoRef(
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "file_name") val fileName: String,
)

/** The photos of the entries (SPEC 3.2, 3.4, 4.4; phase 3a). */
@Dao
interface AttachmentDao {
    /** The photos of [entryId] in their order. */
    @Query(
        "SELECT id, entry_id, mime, width, height, position FROM attachments WHERE entry_id = :entryId " +
            "ORDER BY position, id",
    )
    suspend fun photos(entryId: String): List<PhotoRow>

    @Query("SELECT count(*) FROM attachments WHERE entry_id = :entryId")
    suspend fun count(entryId: String): Int

    /** The position after the last photo of [entryId] (0 for the first). */
    @Query("SELECT coalesce(max(position) + 1, 0) FROM attachments WHERE entry_id = :entryId")
    suspend fun nextPosition(entryId: String): Int

    /** 1 when [entryId] exists and is not in the trash. */
    @Query("SELECT count(*) FROM entries WHERE id = :entryId AND is_deleted = 0")
    suspend fun liveEntry(entryId: String): Int

    @Insert
    suspend fun insert(attachment: AttachmentEntity)

    @Query("SELECT file_name, file_key FROM attachments WHERE id = :id")
    suspend fun file(id: String): PhotoFileRow?

    @Query("SELECT entry_id, file_name FROM attachments WHERE id = :id")
    suspend fun ref(id: String): PhotoRef?

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: String): Int

    /** A photo added or removed is a change of its entry (SPEC 3.2 `version`: bumped by every change). */
    @Query("UPDATE entries SET updated_at = :now, version = version + 1 WHERE id = :entryId")
    suspend fun touchEntry(entryId: String, now: Long)
}
