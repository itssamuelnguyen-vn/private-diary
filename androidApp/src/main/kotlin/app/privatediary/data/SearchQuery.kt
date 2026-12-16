package app.privatediary.data

import androidx.sqlite.db.SimpleSQLiteQuery
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryQueries
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import java.time.LocalDate

/**
 * What the search screen looks for (SPEC 4.7): the text typed and the filters, all of which must match. Never saved
 * anywhere (no search history) and never logged.
 */
data class SearchQuery(
    val text: String = "",
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val tagId: String? = null,
    val mood: Int? = null,
    val favoritesOnly: Boolean = false,
    val withPhotos: Boolean = false,
) {
    /** Nothing to look for: no filter, and no word in the text (blank or punctuation only). */
    val isEmpty: Boolean get() = copy(text = "") == NOTHING && EntryRepository.ftsMatch(text) == null

    override fun toString() = "SearchQuery(***)"

    private companion object {
        val NOTHING = SearchQuery()
    }
}

/**
 * An entry found. [markedTitle] and [markedBody] (a short piece of the body around the match) have every match between
 * [MATCH_START] and [MATCH_END]; both are null when only filters were used.
 */
data class SearchHit(
    val entry: EntrySummary,
    val tags: List<TagEntity>,
    val markedTitle: String? = null,
    val markedBody: String? = null,
) {
    override fun toString() = "SearchHit(${entry.id})"
}

/** At most [SEARCH_LIMIT] entries; [more]: others match too. */
data class SearchResults(val hits: List<SearchHit>, val more: Boolean) {
    override fun toString() = "SearchResults(${hits.size}, more=$more)"
}

/** The most entries a search returns (SPEC 4.7). */
const val SEARCH_LIMIT = 200

/** Control characters: no keyboard types them, so they cannot be taken for the text of an entry. */
const val MATCH_START = '\u0002'
const val MATCH_END = '\u0003'

/**
 * The SQL of a [SearchQuery] (SPEC 3.3, 4.7): constant text with a `?` for every value, so nothing typed is ever SQL.
 *
 * With text, best match first. `ORDER BY rank` alone is done by FTS5 itself (bm25), so titles and snippets are only
 * built for the rows returned; CROSS JOIN keeps the index as the outer loop whatever the filters are, without which
 * SQLite could pick another order and sort. With filters only, newest first, through `idx_entries_timeline`.
 */
internal class SearchSql private constructor(val sql: String, val args: List<Any>) {
    fun bound() = SimpleSQLiteQuery(sql, args.toTypedArray())

    companion object {
        /** Words (FTS5 tokens) of the body shown around the match: about two lines of a card. */
        private const val SNIPPET_TOKENS = 16

        fun of(query: SearchQuery, limit: Int): SearchSql {
            val match = EntryRepository.ftsMatch(query.text)
            val args = mutableListOf<Any>()
            val sql = StringBuilder("SELECT ${EntryQueries.SEARCH_COLUMNS}, ")
            if (match == null) {
                sql.append("NULL AS marked_title, NULL AS marked_body FROM entries e WHERE e.is_deleted = 0")
            } else {
                sql.append("highlight(entries_fts, 0, ?, ?) AS marked_title, ")
                    .append("snippet(entries_fts, 1, ?, ?, '…', $SNIPPET_TOKENS) AS marked_body ")
                    .append("FROM entries_fts CROSS JOIN entries e ON e.rowid = entries_fts.rowid ")
                    .append("WHERE entries_fts MATCH ? AND e.is_deleted = 0")
                repeat(2) { args.addAll(listOf(MATCH_START.toString(), MATCH_END.toString())) }
                args.add(match)
            }
            for ((condition, value) in filters(query)) {
                sql.append(" AND ").append(condition)
                if (value != null) args.add(value)
            }
            val order = if (match == null) EntryQueries.SEARCH_NEWEST_FIRST else "entries_fts.rank"
            sql.append(" ORDER BY ").append(order).append(" LIMIT ?")
            args.add(limit)
            return SearchSql(sql.toString(), args)
        }

        /** Each filter in use: its condition and the value of its `?`, if it has one. */
        private fun filters(q: SearchQuery): List<Pair<String, Any?>> = listOfNotNull(
            q.from?.let { "e.entry_date >= ?" to it.toString() },
            q.to?.let { "e.entry_date <= ?" to it.toString() },
            q.tagId?.let { "e.id IN (SELECT entry_id FROM entry_tags WHERE tag_id = ?)" to it },
            q.mood?.let { "e.mood = ?" to it },
            if (q.favoritesOnly) "e.is_favorite = 1" to null else null,
            if (q.withPhotos) "EXISTS (SELECT 1 FROM attachments a WHERE a.entry_id = e.id)" to null else null,
        )
    }
}

/** Runs [query] with the tags of every entry found; an empty query finds nothing. */
internal suspend fun DiaryDatabase.search(query: SearchQuery, limit: Int = SEARCH_LIMIT): SearchResults {
    if (query.isEmpty) return SearchResults(emptyList(), more = false)
    // One more than shown tells whether there are others.
    val rows = searchDao().rows(SearchSql.of(query, limit + 1).bound())
    val shown = rows.take(limit)
    val links = backupDao().tagLinks(shown.map { it.entry.id }).groupBy({ it.entryId }, { it.tagId })
    val tags = if (links.isEmpty()) emptyList() else tagDao().all()
    val hits = shown.map { row ->
        val ids = links[row.entry.id].orEmpty().toSet()
        SearchHit(row.entry, tags.filter { it.id in ids }, row.markedTitle, row.markedBody)
    }
    return SearchResults(hits, more = rows.size > limit)
}
