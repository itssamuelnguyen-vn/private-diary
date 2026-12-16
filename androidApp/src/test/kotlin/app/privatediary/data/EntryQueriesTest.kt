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
        val body = sql.substringAfter("SELECT ")
        return splitTopLevel(body.substring(0, topLevelFrom(body))).map { part ->
            val p = part.trim()
            if (" AS " in p) p.substringAfterLast(" AS ").trim() else p.substringAfterLast('.')
        }.toSet()
    }

    /** Where the select list ends: the first FROM outside parentheses (a column may be a subquery). */
    private fun topLevelFrom(body: String): Int {
        var depth = 0
        for ((i, c) in body.withIndex()) {
            if (c == '(') depth++
            if (c == ')') depth--
            if (depth == 0 && body.startsWith(" FROM ", i)) return i
        }
        return body.length
    }

    /** The comma-separated items of [list], ignoring commas inside parentheses. */
    private fun splitTopLevel(list: String): List<String> {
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
        return parts
    }

    @Test
    fun `the full-text search returns the same columns as the timeline`() {
        // The timeline list is checked against EntrySummary by Room at compile time; the raw search query is not.
        val timeline = outputColumns("SELECT ${EntryQueries.SUMMARY_COLUMNS} FROM entries")
        assertEquals(11, timeline.size)
        assertEquals(timeline, outputColumns("SELECT ${EntryQueries.SEARCH_COLUMNS} FROM entries e"))
    }
}
