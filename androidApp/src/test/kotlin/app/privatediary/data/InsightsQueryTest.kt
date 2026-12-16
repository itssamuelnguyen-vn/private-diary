package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryTagEntity
import app.privatediary.data.db.InsightsQueries
import app.privatediary.data.db.TagEntity
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.6, 4.8, 4.9 on a real SQLite (Room on Robolectric): what counts, what does not, and no sorting by hand. */
@RunWith(AndroidJUnit4::class)
class InsightsQueryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val today = LocalDate.of(2026, 12, 16)

    @After
    fun close() = db.close()

    private fun entry(id: String, date: String, mood: Int? = null, trashed: Boolean = false) = runBlocking {
        db.entryDao().insert(newEntry(id, date, now = 1, title = "một hai", body = "ba", mood = mood))
        if (trashed) db.trashDao().moveToTrash(id, at = 2)
    }

    private fun tag(entryId: String, name: String) = runBlocking {
        if (db.tagDao().all().none { it.id == name }) db.tagDao().insert(TagEntity(name, name))
        db.tagDao().link(EntryTagEntity(entryId, name))
    }

    @Test
    fun `a month marks its days with the rounded average of the moods there are`() = runBlocking {
        entry("a", "2026-12-01", mood = 5)
        entry("b", "2026-12-01", mood = 4)
        entry("c", "2026-12-01") // no mood: counted as an entry, not in the average
        entry("d", "2026-12-31")
        entry("e", "2026-11-30", mood = 1)
        entry("f", "2026-12-02", mood = 1, trashed = true)
        val marks = db.month(YearMonth.of(2026, 12))
        assertEquals(DayMark(3, 5), marks[LocalDate.of(2026, 12, 1)])
        assertEquals(DayMark(1, null), marks[LocalDate.of(2026, 12, 31)])
        assertEquals(2, marks.size, "another month or the trash is marked: $marks")
    }

    @Test
    fun `earlier years show on this day, without this year or the trash`() = runBlocking {
        entry("2025", "2025-12-16")
        entry("2020", "2020-12-16")
        entry("now", "2026-12-16")
        entry("other", "2025-12-15")
        entry("gone", "2024-12-16", trashed = true)
        tag("2025", "nhà")
        val found = db.onThisDay(today)
        assertEquals(listOf("2025", "2020"), found.map { it.entry.id })
        assertEquals(listOf("nhà"), found.first().tags.map { it.name })
    }

    @Test
    fun `February 29 is found on the 28th of a year without one`() = runBlocking {
        entry("leap", "2024-02-29")
        assertEquals(listOf("leap"), db.onThisDay(LocalDate.of(2027, 2, 28)).map { it.entry.id })
        assertEquals(emptyList(), db.onThisDay(LocalDate.of(2028, 2, 28)).map { it.entry.id })
        assertEquals(listOf("leap"), db.onThisDay(LocalDate.of(2028, 2, 29)).map { it.entry.id })
    }

    @Test
    fun `the totals, the streaks and the tags leave out the trash`() = runBlocking {
        entry("a", "2026-12-16")
        entry("b", "2026-12-15")
        entry("c", "2026-12-14", trashed = true)
        entry("d", "2026-12-13")
        tag("a", "nhà")
        tag("b", "nhà")
        tag("b", "việc")
        tag("c", "việc")
        tag("c", "cũ")
        val stats = db.stats(today)
        assertEquals(3, stats.entries)
        assertEquals(9L, stats.words)
        assertEquals(Streaks(2, 2), stats.streaks, "an entry in the trash joined two runs")
        assertEquals(listOf("nhà" to 2, "việc" to 1), stats.topTags.map { it.name to it.uses })
    }

    @Test
    fun `an empty diary has empty statistics`() = runBlocking {
        assertEquals(DiaryStats(0, 0, Streaks(0, 0), emptyList()), db.stats(today))
        assertTrue(db.moods(today, MoodPeriod.MONTH).all { it.average == null })
    }

    @Test
    fun `entries without a mood, in the trash or in the future do not change the average`() = runBlocking {
        entry("a", "2026-12-14", mood = 4)
        entry("b", "2026-12-15")
        entry("c", "2026-12-16", mood = 1, trashed = true)
        entry("d", "2026-12-17", mood = 1)
        val points = db.moods(today, MoodPeriod.WEEK)
        assertEquals(4.0, points.last().average)
        assertNull(points[points.size - 2].average)
    }

    @Test
    fun `no query of the calendar or the streaks sorts by hand`() {
        val queries = mapOf(
            InsightsQueries.DAYS to arrayOf<Any?>("2026-12-01", "2026-12-31"),
            InsightsQueries.ENTRIES_ON to arrayOf<Any?>("2026-12-01"),
            InsightsQueries.ON_THIS_DAY.replace(":monthDays", "'12-16'") to arrayOf<Any?>("2026-01-01"),
            InsightsQueries.WRITTEN_DAYS to arrayOf<Any?>("2026-12-16"),
            InsightsQueries.MOODS to arrayOf<Any?>("2026-01-01", "2026-12-16"),
        )
        for ((sql, args) in queries) {
            val plan = db.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN $sql", args)).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
            }
            assertTrue(plan.none { "TEMP B-TREE" in it }, "sorts: $plan for $sql")
        }
    }
}
