package app.privatediary.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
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
) {
    override fun toString() = "EntrySummary(id=$id)"
}

private const val SUMMARY_COLUMNS =
    "id, entry_date, created_at, title, substr(body, 1, 200) AS preview, mood, is_favorite, word_count"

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

    /** Newest first; keyset paging ([pageAfter]) keeps every page as fast as the first. */
    @Query(
        "SELECT $SUMMARY_COLUMNS FROM entries WHERE is_deleted = 0 " +
            "ORDER BY entry_date DESC, created_at DESC, id DESC LIMIT :limit",
    )
    suspend fun page(limit: Int): List<EntrySummary>

    @Query(
        "SELECT $SUMMARY_COLUMNS FROM entries WHERE is_deleted = 0 AND (entry_date < :date OR " +
            "(entry_date = :date AND (created_at < :createdAt OR (created_at = :createdAt AND id < :id)))) " +
            "ORDER BY entry_date DESC, created_at DESC, id DESC LIMIT :limit",
    )
    suspend fun pageAfter(date: String, createdAt: Long, id: String, limit: Int): List<EntrySummary>

}

/** The trash (SPEC 3.1, 4.11). */
@Dao
interface TrashDao {
    @Query("SELECT $SUMMARY_COLUMNS FROM entries WHERE is_deleted = 1 ORDER BY deleted_at DESC")
    suspend fun trash(): List<EntrySummary>

    @Query("UPDATE entries SET is_deleted = 1, deleted_at = :at WHERE id = :id AND is_deleted = 0")
    suspend fun moveToTrash(id: String, at: Long): Int

    @Query("UPDATE entries SET is_deleted = 0, deleted_at = NULL WHERE id = :id AND is_deleted = 1")
    suspend fun restore(id: String): Int

    /** Only an entry already in the trash can be deleted for good. */
    @Query("DELETE FROM entries WHERE id = :id AND is_deleted = 1")
    suspend fun deleteTrashed(id: String): Int

    @Query("DELETE FROM entries WHERE is_deleted = 1 AND deleted_at < :cutoff")
    suspend fun purgeTrashedBefore(cutoff: Long): Int
}

/** Full-text search (SPEC 3.3). */
@Dao
interface SearchDao {
    /** entries_fts is a virtual table Room does not know: raw queries only ([EntryQueries]). */
    @RawQuery
    suspend fun summaries(query: SupportSQLiteQuery): List<EntrySummary>

    @RawQuery
    suspend fun countRaw(query: SupportSQLiteQuery): Int

    suspend fun search(match: String, limit: Int): List<EntrySummary> =
        summaries(SimpleSQLiteQuery(EntryQueries.SEARCH, arrayOf<Any>(match, limit)))

    /** Rows in the FTS index (its docsize shadow table), to check the triggers. */
    suspend fun ftsRows(): Int = countRaw(SimpleSQLiteQuery("SELECT count(*) FROM entries_fts_docsize"))
}

object EntryQueries {
    const val SEARCH =
        "SELECT e.id, e.entry_date, e.created_at, e.title, substr(e.body, 1, 200) AS preview, e.mood, " +
            "e.is_favorite, e.word_count FROM entries_fts JOIN entries e ON e.rowid = entries_fts.rowid " +
            "WHERE entries_fts MATCH ? AND e.is_deleted = 0 ORDER BY bm25(entries_fts) LIMIT ?"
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
}
