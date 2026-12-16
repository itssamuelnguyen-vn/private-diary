package app.privatediary.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.db.EntrySummary
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sodium
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The entries found by [text] alone, for the tests that only need to know which. */
internal suspend fun EntryRepository.search(text: String): List<EntrySummary> =
    search(SearchQuery(text)).hits.map { it.entry }

/**
 * Phase 3b search on the phone (SPEC 3.3, 4.7, 10.2, 10.4): the FTS5 of the packaged SQLCipher, which no JVM test has.
 */
@RunWith(AndroidJUnit4::class)
class SearchInstrumentedTest {
    private val fileName = "test-" + Uuid7.generate() + ".db"
    private var now = 1_800_000_000_000L
    private val session = SessionManager()
    private val holder = DatabaseHolder(TestApp.context, session, fileName = fileName, clock = { now })
    private val entries = EntryRepository(holder, clock = { now })
    private val tags = TagRepository(holder)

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

    private fun mark(text: String) = "$MATCH_START$text$MATCH_END"

    @Test
    fun theLastWordMatchesAsItIsTyped() = runBlocking<Unit> {
        val diary = entries.create(title = "Nhật ký", body = "Một ngày ở Đà Nẵng")
        for (typed in listOf("n", "nh", "nhâ", "nhat", "nhat k", "da na", "đà nẵ")) {
            assertEquals(listOf(diary.id), entries.search(typed).map { it.id }, "typed '$typed'")
        }
        assertTrue(entries.search("nha ky").isEmpty(), "only the last word may be unfinished")
        assertEquals(listOf(diary.id), entries.search("nhat - ky").map { it.id }, "punctuation alone is ignored")
    }

    @Test
    fun matchesAreMarkedInTheTitleAndInASnippetOfTheBody() = runBlocking<Unit> {
        val far = "chữ ".repeat(200)
        entries.create(title = "Đường về", body = far + "rồi tới con đường cũ " + far)
        val hit = entries.search(SearchQuery("duong")).hits.single()
        assertEquals(mark("Đường") + " về", hit.markedTitle)
        val body = requireNotNull(hit.markedBody)
        assertTrue(mark("đường") in body, "the snippet shows the match")
        assertTrue(body.startsWith("…") && body.endsWith("…"), "the snippet is cut on both sides")
        assertTrue(body.length < 200, "the snippet is short: ${body.length}")
    }

    @Test
    fun textAndEveryFilterTogether() = runBlocking<Unit> {
        val day = LocalDate.of(2026, 12, 5)
        val work = tags.getOrCreate("Việc")
        val wanted = entries.create("họp", "biển", day, mood = 4, isFavorite = true)
        tags.attach(wanted.id, work.id)
        entries.create("họp", "biển", day.minusDays(1), mood = 4, isFavorite = true)
        entries.create("họp", "biển", day, mood = 2, isFavorite = true)
        entries.create("họp", "biển", day, mood = 4)
        val query = SearchQuery("bien", from = day, to = day, tagId = work.id, mood = 4, favoritesOnly = true)
        val hit = entries.search(query).hits.single()
        assertEquals(wanted.id, hit.entry.id)
        assertEquals(listOf("Việc"), hit.tags.map { it.name })
        assertTrue(entries.search(query.copy(withPhotos = true)).hits.isEmpty(), "no entry has a photo")
        assertEquals(3, entries.search(query.copy(tagId = null, mood = null, from = null)).hits.size)
    }

    @Test
    fun theBestMatchComesFirstAndNothingIsSortedByHand() = runBlocking<Unit> {
        val weak = entries.create("", "biển " + "chữ ".repeat(300), LocalDate.of(2026, 12, 9))
        val strong = entries.create("Biển", "biển biển", LocalDate.of(2020, 1, 1))
        assertEquals(listOf(strong.id, weak.id), entries.search("biển").map { it.id })
        val everything = SearchQuery("bien", LocalDate.MIN, LocalDate.of(2030, 1, 1), "t", 3, true, true)
        for (query in listOf(SearchQuery("bien"), everything, everything.copy(text = ""))) {
            val sql = SearchSql.of(query, SEARCH_LIMIT)
            val plan = holder.withDb { db ->
                db.query("EXPLAIN QUERY PLAN " + sql.sql, sql.args.toTypedArray()).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
                }
            }
            println("PLAN search: $plan")
            assertTrue(plan.none { "TEMP B-TREE" in it }, "the search sorts: $plan")
        }
    }

    @Test
    fun afterALockTheSearchIsRefused() = runBlocking<Unit> {
        entries.create(title = "biển", body = "")
        session.lock()
        assertFailsWith<SessionLockedException> { entries.search(SearchQuery("bien")) }
    }

    @Test
    fun tenThousandEntriesAreSearchedQuickly() = runBlocking<Unit> {
        val words = ("hôm nay trời mưa đi làm về muộn gặp lại bạn cũ đọc xong cuốn sách nhật ký đường biển núi nhà " +
            "người nói chuyện buồn vui").split(" ")
        holder.withDb { db ->
            repeat(10) { part ->
                db.entryDao().insertAll(
                    List(1_000) { i ->
                        val n = part * 1_000 + i
                        newEntry(
                            id = Uuid7.generate(),
                            entryDate = "20%02d-%02d-%02d".format(10 + n % 16, n / 28 % 12 + 1, n % 28 + 1),
                            now = now + n,
                            title = "Bài $n",
                            // 200 words, in an order that differs from entry to entry.
                            body = List(200) { w -> words[(n * 7 + w * (1 + n % 11)) % words.size] }.joinToString(" "),
                            mood = n % 5 + 1,
                        )
                    },
                )
            }
        }
        val queries = listOf(
            SearchQuery("nhat ky"), SearchQuery("n"), SearchQuery("duong bien"), SearchQuery("Bài 9999"),
            SearchQuery("nhat", mood = 3), SearchQuery(mood = 3), SearchQuery("không có"),
        )
        entries.search(queries.first()) // warm-up
        val slow = queries.mapIndexedNotNull { i, query ->
            val times = List(5) {
                val start = System.nanoTime()
                entries.search(query)
                (System.nanoTime() - start) / 1_000_000
            }.sorted()
            println("PERF search #$i among 10000: median ${times[2]} ms, all $times")
            "#$i took ${times[2]} ms".takeIf { times[2] >= 300 }
        }
        assertTrue(slow.isEmpty(), "over the 300 ms of SPEC 10.4: $slow")
    }
}
