package app.privatediary.data

import app.privatediary.data.db.EntryQueries
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every query that Room maps to `EntrySummary` returns exactly its columns. The raw FTS search query is not checked by
 * Room at compile time; on the phone it lacked `origin` and crashed (device run 2026-12-04, SPEC 4.7).
 */
class EntryQueriesTest {
    /** Output names of a SELECT list: the alias after AS, or the column without its table prefix. */
    private fun outputColumns(sql: String): Set<String> {
        val list = sql.substringAfter("SELECT ").substringBefore(" FROM ")
        val parts = mutableListOf<String>()
        var depth = 0
        val current = StringBuilder()
        for (c in list) {
            when {
                c == '(' -> depth++.also { current.append(c) }
                c == ')' -> depth--.also { current.append(c) }
                c == ',' && depth == 0 -> parts += current.toString().also { current.clear() }
                else -> current.append(c)
            }
        }
        parts += current.toString()
        return parts.map { part ->
            val p = part.trim()
            if (" AS " in p) p.substringAfterLast(" AS ").trim() else p.substringAfterLast('.')
        }.toSet()
    }

    @Test
    fun `the full-text search returns the same columns as the timeline`() {
        // The timeline list is checked against EntrySummary by Room at compile time; the raw search query is not.
        val timeline = outputColumns("SELECT ${EntryQueries.SUMMARY_COLUMNS} FROM entries")
        assertEquals(10, timeline.size)
        assertEquals(timeline, outputColumns("SELECT ${EntryQueries.SEARCH_COLUMNS} FROM entries e"))
    }
}
