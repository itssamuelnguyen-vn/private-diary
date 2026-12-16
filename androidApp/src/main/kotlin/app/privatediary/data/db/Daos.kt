package app.privatediary.data.db

import androidx.room.ColumnInfo
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/** One row of the timeline: no full body (a short preview only). */
data class EntrySummary(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "entry_date") val entryDate: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "preview") val preview: String,
    @ColumnInfo(name = "mood") val mood: Int?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "word_count") val wordCount: Int,
    @ColumnInfo(name = "origin") val origin: String = "android",
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** The first photo of the entry (SPEC 4.3: its thumbnail on the card), or null. */
    @ColumnInfo(name = "first_photo_id") val firstPhotoId: String? = null,
) {
    override fun toString() = "EntrySummary(id=$id)"
}


@Dao
interface EntryDao {
    @Insert
    suspend fun insert(entry: EntryEntity)

    @Insert
    suspend fun insertAll(entries: List<EntryEntity>)

    @Update
    suspend fun update(entry: EntryEntity): Int

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: String): EntryEntity?

    @Query("SELECT count(*) FROM entries")
    suspend fun count(): Int

    /**
     * Timeline (SPEC 4.3), newest first; optional filters: favourites only, one tag, with photos only. Room
     * invalidates it on writes.
     */
    @Query(EntryQueries.TIMELINE)
    fun timeline(favoritesOnly: Boolean, tagId: String?, withPhotos: Boolean): PagingSource<Int, EntrySummary>

    @Query(
        "UPDATE entries SET is_favorite = :favorite, updated_at = :now, version = version + 1 " +
            "WHERE id = :id AND is_favorite != :favorite",
    )
    suspend fun setFavorite(id: String, favorite: Boolean, now: Long): Int

    /** Newest first; keyset paging ([pageAfter]) keeps every page as fast as the first. */
    @Query(EntryQueries.PAGE)
    suspend fun page(limit: Int): List<EntrySummary>

    @Query(EntryQueries.PAGE_AFTER)
    suspend fun pageAfter(date: String, createdAt: Long, id: String, limit: Int): List<EntrySummary>

}

/** The trash (SPEC 3.1, 4.11). */
@Dao
interface TrashDao {
    /**
     * The trash (SPEC 4.11): only entries trashed at or after [cutoff] ([TrashPolicy.purgeCutoff]). One past its 30
     * days is gone for the user even before the purge deletes the row (UI audit 2026-12-14 #24).
     */
    @Query(
        "SELECT ${EntryQueries.SUMMARY_COLUMNS} FROM entries WHERE is_deleted = 1 AND deleted_at >= :cutoff " +
            "ORDER BY deleted_at DESC",
    )
    suspend fun trash(cutoff: Long): List<EntrySummary>

    @Query("UPDATE entries SET is_deleted = 1, deleted_at = :at WHERE id = :id AND is_deleted = 0")
    suspend fun moveToTrash(id: String, at: Long): Int

    /** Only an entry still within its 30 days (review #7: a trash screen left open past them brings nothing back). */
    @Query(
        "UPDATE entries SET is_deleted = 0, deleted_at = NULL " +
            "WHERE id = :id AND is_deleted = 1 AND deleted_at >= :cutoff",
    )
    suspend fun restore(id: String, cutoff: Long): Int

    /** Only an entry already in the trash can be deleted for good. */
    @Query("DELETE FROM entries WHERE id = :id AND is_deleted = 1")
    suspend fun deleteTrashed(id: String): Int

    @Query("DELETE FROM entries WHERE is_deleted = 1 AND (deleted_at IS NULL OR deleted_at < :cutoff)")
    suspend fun purgeTrashedBefore(cutoff: Long): Int
}

/** One row of a search: the entry and, when text was searched, its title and a piece of its body with marks. */
data class SearchRow(
    @Embedded val entry: EntrySummary,
    @ColumnInfo(name = "marked_title") val markedTitle: String?,
    @ColumnInfo(name = "marked_body") val markedBody: String?,
) {
    override fun toString() = "SearchRow(${entry.id})"
}

/** Search (SPEC 3.3, 4.7). */
@Dao
interface SearchDao {
    /** entries_fts is a virtual table Room does not know: raw queries only (`SearchSql`). */
    @RawQuery
    suspend fun rows(query: SupportSQLiteQuery): List<SearchRow>

    @RawQuery
    suspend fun countRaw(query: SupportSQLiteQuery): Int

    /** Rows in the FTS index (its docsize shadow table), to check the triggers. */
    suspend fun ftsRows(): Int = countRaw(SimpleSQLiteQuery("SELECT count(*) FROM entries_fts_docsize"))
}

object EntryQueries {
    /**
     * The id of the first photo of the entry (SPEC 4.3: the card's thumbnail): the lowest `position`, then the lowest
     * id, as the photo grid orders them. Aggregates instead of ORDER BY ... LIMIT 1, so nothing is sorted (SPEC
     * 10.4); both read idx_attachments_entry. [FIRST_PHOTO_OF_E] is the same for the alias `e` of the search.
     */
    private const val FIRST_PHOTO =
        "(SELECT min(a.id) FROM attachments a WHERE a.entry_id = entries.id AND a.position = " +
            "(SELECT min(b.position) FROM attachments b WHERE b.entry_id = entries.id)) AS first_photo_id"
    private const val FIRST_PHOTO_OF_E =
        "(SELECT min(a.id) FROM attachments a WHERE a.entry_id = e.id AND a.position = " +
            "(SELECT min(b.position) FROM attachments b WHERE b.entry_id = e.id)) AS first_photo_id"

    /** The columns of [EntrySummary], for every query Room maps to it. */
    const val SUMMARY_COLUMNS: String =
        "id, entry_date, created_at, title, substr(body, 1, 200) AS preview, mood, is_favorite, word_count, origin, " +
            "deleted_at, $FIRST_PHOTO"

    /** Newest first: the order of every timeline query, and of the index that serves it. */
    private const val NEWEST_FIRST = "ORDER BY entry_date DESC, created_at DESC, id DESC"

    /** Timeline (SPEC 4.3) with its optional filters: favourites only, one tag, with photos only. */
    const val TIMELINE: String =
        "SELECT $SUMMARY_COLUMNS FROM entries " +
            "WHERE is_deleted = 0 AND (:favoritesOnly = 0 OR is_favorite = 1) " +
            "AND (:tagId IS NULL OR id IN (SELECT entry_id FROM entry_tags WHERE tag_id = :tagId)) " +
            "AND (:withPhotos = 0 OR EXISTS (SELECT 1 FROM attachments p WHERE p.entry_id = entries.id)) " +
            NEWEST_FIRST

    /** First page, newest first. */
    const val PAGE: String = "SELECT $SUMMARY_COLUMNS FROM entries WHERE is_deleted = 0 $NEWEST_FIRST LIMIT :limit"

    /** The page after an entry (keyset paging): as fast as the first page. */
    const val PAGE_AFTER: String =
        "SELECT $SUMMARY_COLUMNS FROM entries WHERE is_deleted = 0 AND (entry_date < :date OR " +
            "(entry_date = :date AND (created_at < :createdAt OR (created_at = :createdAt AND id < :id)))) " +
            "$NEWEST_FIRST LIMIT :limit"

    /** Search: the same columns as [SUMMARY_COLUMNS] (checked by EntryQueriesTest; Room cannot check it). */
    const val SEARCH_COLUMNS =
        "e.id, e.entry_date, e.created_at, e.title, substr(e.body, 1, 200) AS preview, e.mood, " +
            "e.is_favorite, e.word_count, e.origin, e.deleted_at, $FIRST_PHOTO_OF_E"

    /** [NEWEST_FIRST] for a search without text. */
    const val SEARCH_NEWEST_FIRST = "e.entry_date DESC, e.created_at DESC, e.id DESC"
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: TagEntity)

    @Query("SELECT * FROM tags ORDER BY name")
    suspend fun all(): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(link: EntryTagEntity)

    @Query("DELETE FROM entry_tags WHERE entry_id = :entryId AND tag_id = :tagId")
    suspend fun unlink(entryId: String, tagId: String)

    @Query("SELECT t.* FROM tags t JOIN entry_tags et ON et.tag_id = t.id WHERE et.entry_id = :entryId ORDER BY t.name")
    suspend fun tagsOf(entryId: String): List<TagEntity>

    @Query("SELECT count(*) FROM entry_tags")
    suspend fun links(): Int

    @Query("UPDATE tags SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE tags SET color = :color WHERE id = :id")
    suspend fun setColor(id: String, color: Int?)

    /** Deleting a tag removes its links (cascade); the entries stay (SPEC 4.10). */
    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: String)

    /** Merge step: every entry of [from] also gets [into] (no duplicates). */
    @Query(
        "INSERT OR IGNORE INTO entry_tags (entry_id, tag_id) " +
            "SELECT entry_id, :into FROM entry_tags WHERE tag_id = :from",
    )
    suspend fun copyLinks(from: String, into: String)
}

/** `settings_secure` (SPEC 3.2): settings readable only once unlocked, such as the KEK copies of SPEC 7.3. */
@Dao
interface SecureSettingDao {
    @Query("SELECT value FROM settings_secure WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: SecureSettingEntity)

    @Query("DELETE FROM settings_secure WHERE `key` = :key")
    suspend fun remove(key: String)
}

/** An attachment without its file key: what a backup manifest lists (SPEC 7.1). */
data class AttachmentInfoRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "mime") val mime: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "width") val width: Int?,
    @ColumnInfo(name = "height") val height: Int?,
    @ColumnInfo(name = "sha256") val sha256: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Reads for a backup (SPEC 7.1): entries page by page in id order, everything else at once. */
@Dao
interface BackupDao {
    @Query("SELECT count(*) FROM entries")
    suspend fun entryCount(): Int

    @Query("SELECT * FROM entries WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun entriesAfter(after: String, limit: Int): List<EntryEntity>

    @Query("SELECT * FROM entry_tags WHERE entry_id IN (:entryIds)")
    suspend fun tagLinks(entryIds: List<String>): List<EntryTagEntity>

    @Query(
        "SELECT id, entry_id, kind, mime, size_bytes, width, height, sha256, position, created_at FROM attachments " +
            "ORDER BY entry_id, position, id",
    )
    suspend fun attachmentInfos(): List<AttachmentInfoRow>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun attachment(id: String): AttachmentEntity?

    @Query("SELECT * FROM templates ORDER BY position, id")
    suspend fun templates(): List<TemplateEntity>
}
