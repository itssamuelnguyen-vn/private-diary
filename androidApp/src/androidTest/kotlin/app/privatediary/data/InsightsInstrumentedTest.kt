package app.privatediary.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.db.InsightsQueries
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sodium
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 3c on the phone (SPEC 4.6, 4.8, 4.9): the calendar, "on this day" and the statistics in SQLCipher, with its own
 * version of SQLite. What they count is tested on the JVM (InsightsQueryTest); here that they run, refuse a locked
 * session, and how long they take on a large diary.
 */
@RunWith(AndroidJUnit4::class)
class InsightsInstrumentedTest {
    private val fileName = "test-" + Uuid7.generate() + ".db"
    private val session = SessionManager()
    private val holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
    private val entries = EntryRepository(holder)
    private val insights = InsightsRepository(holder)
    private val today = LocalDate.of(2026, 12, 16)

    @Before
    fun setUp() {
        installDataLayer(session, AutosaveRegistry(), holder)
        session.open(Sodium.primitives.randomBytes(32), session.lockGeneration())
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
        TestApp.context.deleteDatabase(fileName)
    }

    @Test
    fun theCalendarTheEarlierYearsAndTheStatisticsAgreeWithTheDiary() = runBlocking<Unit> {
        entries.create("a b", "c", today, mood = 4)
        entries.create("a", "", today.minusDays(1), mood = 2)
        val old = entries.create("xưa", "", today.minusYears(3))
        val gone = entries.create("bỏ", "", today.minusYears(2))
        entries.moveToTrash(gone.id)
        assertEquals(DayMark(1, 4), insights.month(YearMonth.from(today))[today])
        assertEquals(listOf("a b"), insights.entriesOn(today).map { it.entry.title })
        assertEquals(listOf(old.id), insights.onThisDay(today).map { it.entry.id })
        val stats = insights.stats(today)
        assertEquals(3, stats.entries)
        assertEquals(5L, stats.words)
        assertEquals(Streaks(2, 2), stats.streaks)
        assertEquals(3.0, insights.moods(today, MoodPeriod.WEEK, DayOfWeek.MONDAY).last().average)
    }

    @Test
    fun afterALockNothingIsRead() = runBlocking<Unit> {
        session.lock()
        assertFailsWith<SessionLockedException> { insights.stats(today) }
        assertFailsWith<SessionLockedException> { insights.month(YearMonth.from(today)) }
    }

    @Test
    fun aLargeDiaryIsCountedWithoutSortingTheDays() = runBlocking<Unit> {
        holder.withDb { db ->
            repeat(10) { part ->
                db.entryDao().insertAll(
                    List(1_000) { i ->
                        val n = part * 1_000 + i
                        newEntry(
                            id = Uuid7.generate(),
                            entryDate = today.minusDays(n.toLong() / 2).toString(),
                            now = 1_800_000_000_000L + n,
                            title = "Bài $n",
                            body = "Hôm nay trời mưa ".repeat(20),
                            mood = n % 6 + 1,
                        ).let { if (it.mood == 6) it.copy(mood = null) else it }
                    },
                )
            }
            val month = arrayOf<Any?>("2026-12-01", "2026-12-31")
            val plan = db.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN ${InsightsQueries.DAYS}", month)).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
            }
            assertTrue(plan.none { "TEMP B-TREE" in it }, "the calendar sorts: $plan")
        }
        assertEquals(Streaks(5_000, 5_000), insights.stats(today).streaks)
        val work = mapOf<String, suspend () -> Any>(
            "calendar month" to { insights.month(YearMonth.from(today)) },
            "on this day" to { insights.onThisDay(today) },
            "statistics" to { insights.stats(today) },
            "moods by month" to { insights.moods(today, MoodPeriod.MONTH, DayOfWeek.MONDAY) },
        )
        for ((name, run) in work) {
            val times = List(5) {
                val start = System.nanoTime()
                run()
                (System.nanoTime() - start) / 1_000_000
            }.sorted()
            println("PERF $name among 10000: median ${times[2]} ms, all $times")
            // SPEC 10.4 has no limit for these; a second would be felt when the tab opens.
            assertTrue(times[2] < 1_000, "$name took ${times[2]} ms")
        }
    }
}
