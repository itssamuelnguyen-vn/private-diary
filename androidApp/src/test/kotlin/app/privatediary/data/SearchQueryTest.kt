package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryTagEntity
import app.privatediary.data.db.TagEntity
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.7: the query a search builds, and its filters on a real SQLite (Room on Robolectric). Robolectric's SQLite has
 * no FTS5: searching text, the marks and the order by relevance are checked on the phone (SearchInstrumentedTest).
 */
@RunWith(AndroidJUnit4::class)
class SearchQueryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private fun entry(id: String, date: String, mood: Int? = null, favorite: Boolean = false) = runBlocking {
        db.entryDao().insert(newEntry(id, date, now = 1, title = id, body = "b", mood = mood, isFavorite = favorite))
    }

    private fun photo(entryId: String) = db.openHelper.writableDatabase.execSQL(
        "INSERT INTO attachments (id, entry_id, kind, mime, file_name, file_key, size_bytes, sha256, created_at) " +
            "VALUES (?, ?, 'image', 'image/jpeg', ?, x'00', 1, '00', 1)",
        arrayOf<Any?>("p-$entryId", entryId, "f-$entryId"),
    )

    private fun tag(entryId: String, vararg names: String) = runBlocking {
        for (name in names) {
            if (db.tagDao().all().none { it.id == name }) db.tagDao().insert(TagEntity(name, name))
            db.tagDao().link(EntryTagEntity(entryId, name))
        }
    }

    private fun find(query: SearchQuery, limit: Int = SEARCH_LIMIT) = runBlocking { db.search(query, limit) }

    private fun ids(query: SearchQuery) = find(query).hits.map { it.entry.id }

    @Test
    fun `text is a bound value and never part of the SQL`() {
        val typed = "x'; DROP TABLE entries; --"
        val sql = SearchSql.of(SearchQuery(text = typed, tagId = typed), limit = 5)
        assertFalse("DROP" in sql.sql)
        assertTrue(typed in sql.args)
    }

    @Test
    fun `every combination of filters binds one value per placeholder`() {
        val day = LocalDate.of(2026, 12, 1)
        for (bits in 0 until 128) {
            fun on(bit: Int) = bits and (1 shl bit) != 0
            val query = SearchQuery(
                text = if (on(0)) "nhật ký" else "",
                from = day.takeIf { on(1) },
                to = day.takeIf { on(2) },
                tagId = "t".takeIf { on(3) },
                mood = 4.takeIf { on(4) },
                favoritesOnly = on(5),
                withPhotos = on(6),
            )
            val sql = SearchSql.of(query, limit = 5)
            assertEquals(sql.sql.count { it == '?' }, sql.args.size, sql.sql)
            assertEquals(5, sql.args.last())
        }
    }

    @Test
    fun `text is ordered by relevance and filters alone by date`() {
        assertTrue("ORDER BY entries_fts.rank LIMIT ?" in SearchSql.of(SearchQuery("a"), 5).sql)
        val filtersOnly = SearchSql.of(SearchQuery(favoritesOnly = true), 5).sql
        assertTrue("ORDER BY e.entry_date DESC" in filtersOnly)
        assertFalse("entries_fts" in filtersOnly)
    }

    @Test
    fun `a query without a word or a filter is empty and finds nothing`() {
        entry("a", "2026-12-01")
        assertTrue(SearchQuery().isEmpty)
        assertTrue(SearchQuery(text = " - ").isEmpty)
        assertFalse(SearchQuery(text = "a").isEmpty)
        assertFalse(SearchQuery(mood = 1).isEmpty)
        assertEquals(emptyList(), ids(SearchQuery(text = " - ")))
    }

    @Test
    fun `the date range includes both of its days`() {
        listOf("2026-11-30", "2026-12-01", "2026-12-05", "2026-12-06").forEach { entry(it, it) }
        val first = LocalDate.of(2026, 12, 1)
        val last = LocalDate.of(2026, 12, 5)
        assertEquals(listOf("2026-12-05", "2026-12-01"), ids(SearchQuery(from = first, to = last)))
        assertEquals(listOf("2026-12-06", "2026-12-05", "2026-12-01"), ids(SearchQuery(from = first)))
        assertEquals(listOf("2026-12-01", "2026-11-30"), ids(SearchQuery(to = first)))
    }

    @Test
    fun `each filter keeps only what matches and all of them must match`() {
        entry("plain", "2026-12-01")
        entry("happy", "2026-12-02", mood = 5)
        entry("star", "2026-12-03", favorite = true)
        entry("all", "2026-12-04", mood = 5, favorite = true)
        photo("plain")
        photo("all")
        tag("star", "work")
        tag("all", "work")
        assertEquals(listOf("all", "happy"), ids(SearchQuery(mood = 5)))
        assertEquals(listOf("all", "star"), ids(SearchQuery(favoritesOnly = true)))
        assertEquals(listOf("all", "plain"), ids(SearchQuery(withPhotos = true)))
        assertEquals(listOf("all", "star"), ids(SearchQuery(tagId = "work")))
        val every = SearchQuery(mood = 5, favoritesOnly = true, withPhotos = true, tagId = "work")
        assertEquals(listOf("all"), ids(every))
    }

    @Test
    fun `entries in the trash are not found`() {
        entry("gone", "2026-12-01", favorite = true)
        runBlocking { db.trashDao().moveToTrash("gone", at = 2) }
        assertEquals(emptyList(), ids(SearchQuery(favoritesOnly = true)))
    }

    @Test
    fun `an entry comes with its own tags by name and without marks when no text was searched`() {
        entry("a", "2026-12-02", mood = 3)
        entry("b", "2026-12-01", mood = 3)
        tag("a", "việc", "nhà")
        tag("b", "việc")
        val hits = find(SearchQuery(mood = 3)).hits
        assertEquals(listOf(listOf("nhà", "việc"), listOf("việc")), hits.map { hit -> hit.tags.map { it.name } })
        assertNull(hits.first().markedTitle)
        assertNull(hits.first().markedBody)
    }

    @Test
    fun `the limit is exact and says whether there are more`() {
        repeat(3) { entry("e$it", "2026-12-0${it + 1}", mood = 2) }
        val cut = find(SearchQuery(mood = 2), limit = 2)
        assertEquals(listOf("e2", "e1"), cut.hits.map { it.entry.id })
        assertTrue(cut.more)
        val whole = find(SearchQuery(mood = 2), limit = 3)
        assertEquals(3, whole.hits.size)
        assertFalse(whole.more)
    }

    @Test
    fun `nothing typed or found is in a toString`() {
        entry("a", "2026-12-02", mood = 3)
        assertFalse("bí mật" in SearchQuery(text = "bí mật", mood = 3).toString())
        val results = find(SearchQuery(mood = 3))
        assertEquals("SearchResults(1, more=false)", results.toString())
        assertEquals("SearchHit(a)", results.hits.single().toString())
    }
}
