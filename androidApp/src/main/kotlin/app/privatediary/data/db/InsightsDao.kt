package app.privatediary.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query

/** One day with entries: how many, and their average mood (null when none of them has one). */
data class DayRow(
    @ColumnInfo(name = "date") val date: String,
    @ColumnInfo(name = "entries") val entries: Int,
    @ColumnInfo(name = "mood") val mood: Double?,
)

/** The moods of one day: their sum and how many entries have one. */
data class MoodRow(
    @ColumnInfo(name = "date") val date: String,
    @ColumnInfo(name = "total") val total: Int,
    @ColumnInfo(name = "count") val count: Int,
)

data class TotalsRow(
    @ColumnInfo(name = "entries") val entries: Int,
    @ColumnInfo(name = "words") val words: Long,
)

/** A tag and how many entries have it. */
data class TagUse(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "uses") val uses: Int,
) {
    override fun toString() = "TagUse($id)"
}

/** Calendar, "on this day" and statistics (SPEC 4.6, 4.8, 4.9). Entries in the trash never count. */
@Dao
interface InsightsDao {
    @Query(InsightsQueries.DAYS)
    suspend fun days(from: String, to: String): List<DayRow>

    @Query(InsightsQueries.ENTRIES_ON)
    suspend fun entriesOn(date: String): List<EntrySummary>

    @Query(InsightsQueries.ON_THIS_DAY)
    suspend fun onThisDay(monthDays: List<String>, before: String): List<EntrySummary>

    @Query(InsightsQueries.TOTALS)
    suspend fun totals(): TotalsRow

    @Query(InsightsQueries.WRITTEN_DAYS)
    suspend fun writtenDays(until: String): List<String>

    @Query(InsightsQueries.MOODS)
    suspend fun moods(from: String, to: String): List<MoodRow>

    @Query(InsightsQueries.TOP_TAGS)
    suspend fun topTags(limit: Int): List<TagUse>
}

object InsightsQueries {
    /** `avg` skips entries without a mood. */
    const val DAYS: String =
        "SELECT entry_date AS date, count(*) AS entries, avg(mood) AS mood FROM entries " +
            "WHERE is_deleted = 0 AND entry_date BETWEEN :from AND :to GROUP BY entry_date"

    const val ENTRIES_ON: String =
        "SELECT ${EntryQueries.SUMMARY_COLUMNS} FROM entries WHERE is_deleted = 0 AND entry_date = :date " +
            "ORDER BY created_at DESC, id DESC"

    /** The days as "MM-DD"; before: the first day of this year, so only earlier years. Newest first. */
    const val ON_THIS_DAY: String =
        "SELECT ${EntryQueries.SUMMARY_COLUMNS} FROM entries WHERE is_deleted = 0 AND entry_date < :before " +
            "AND substr(entry_date, 6) IN (:monthDays) ORDER BY entry_date DESC, created_at DESC, id DESC"

    const val TOTALS: String =
        "SELECT count(*) AS entries, coalesce(sum(word_count), 0) AS words FROM entries WHERE is_deleted = 0"

    const val WRITTEN_DAYS: String =
        "SELECT DISTINCT entry_date FROM entries WHERE is_deleted = 0 AND entry_date <= :until ORDER BY entry_date"

    const val MOODS: String =
        "SELECT entry_date AS date, sum(mood) AS total, count(mood) AS count FROM entries " +
            "WHERE is_deleted = 0 AND mood IS NOT NULL AND entry_date BETWEEN :from AND :to GROUP BY entry_date"

    const val TOP_TAGS: String =
        "SELECT t.id, t.name, count(*) AS uses FROM entry_tags et JOIN entries e ON e.id = et.entry_id " +
            "JOIN tags t ON t.id = et.tag_id WHERE e.is_deleted = 0 GROUP BY t.id ORDER BY uses DESC, t.name LIMIT :limit"
}
