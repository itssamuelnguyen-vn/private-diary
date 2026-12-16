package app.privatediary.data

import androidx.paging.PagingSource
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.db.EntryQueries
import app.privatediary.data.db.EntrySummary
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.NewPhoto
import app.privatediary.domain.PhotoInsert
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sodium
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 3.2, 4.3, 4.4, 10.4 (phase 3a) on the phone, in a real SQLCipher database: photo rows survive a lock and an
 * unlock with their key; the 20-photo limit holds in the transaction; no photo goes to an entry in the trash; rows go
 * with their entry when it is deleted for good; the timeline names the first photo, filters by photos and still
 * sorts nothing with SQLCipher's SQLite.
 */
@RunWith(AndroidJUnit4::class)
class AttachmentDbInstrumentedTest {
    private val fileName = "test-att-db-" + Uuid7.generate() + ".db"
    private val dek = Sodium.primitives.randomBytes(32)
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private lateinit var photos: PhotoRepository
    private lateinit var entries: EntryRepository

    @Before
    fun setUp() {
        session = SessionManager()
        holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
        installDataLayer(session, AutosaveRegistry(), holder)
        unlock()
        holder.createEmpty()
        photos = PhotoRepository(holder)
        entries = EntryRepository(holder)
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(fileName)
    }

    private fun unlock() = check(session.open(dek.copyOf(), session.lockGeneration()))

    private fun photo(id: String, entryId: String, key: ByteArray = ByteArray(32) { 3 }) = // TEST FIXTURE ONLY
        NewPhoto(id, entryId, "image/jpeg", "f$id", key, 100, 2560, 1920, "ab", 1)

    @Test
    fun rowsAndKeysSurviveALock() = runBlocking<Unit> {
        val e = entries.create(title = "t")
        val key = Sodium.primitives.randomBytes(32)
        assertEquals(PhotoInsert.INSERTED, photos.insert(photo("p1", e.id, key.copyOf()), 20) {})
        session.lock()
        check(session.awaitCleanup(5_000))
        unlock()
        assertContentEquals(key, photos.file("p1")?.fileKey)
        assertEquals(listOf("p1"), photos.photos(e.id).map { it.id })
    }

    @Test
    fun theTwentyFirstPhotoIsRefused() = runBlocking<Unit> {
        val e = entries.create(title = "t")
        repeat(20) { assertEquals(PhotoInsert.INSERTED, photos.insert(photo("p$it", e.id), 20) {}) }
        assertEquals(PhotoInsert.FULL, photos.insert(photo("p20", e.id), 20) {})
        assertEquals(20, photos.count(e.id))
    }

    @Test
    fun noPhotoGoesToAnEntryInTheTrashAndRowsGoWithTheirEntry() = runBlocking<Unit> {
        val e = entries.create(title = "t")
        photos.insert(photo("p1", e.id), 20) {}
        entries.moveToTrash(e.id)
        assertEquals(PhotoInsert.NO_ENTRY, photos.insert(photo("p2", e.id), 20) {})
        entries.deleteForever(e.id)
        val left = holder.withDb { db ->
            db.query(SimpleSQLiteQuery("SELECT count(*) FROM attachments")).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals(0, left)
    }

    @Test
    fun theTimelineNamesTheFirstPhotoAndSortsNothing() = runBlocking<Unit> {
        val e = entries.create(title = "t")
        entries.create(title = "no photo")
        photos.insert(photo("b", e.id), 20) {}
        photos.insert(photo("a", e.id), 20) {}
        val page = entries.page().associateBy { it.id }
        assertEquals("b", page.getValue(e.id).firstPhotoId)
        holder.withDb { db ->
            for (args in listOf(arrayOf<Any?>(0, null, 0), arrayOf<Any?>(0, null, 1))) {
                val plan = db.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN ${EntryQueries.TIMELINE}", args)).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
                }
                assertTrue(plan.none { "TEMP B-TREE" in it }, "the timeline sorts: $plan")
            }
        }
    }

    @Test
    fun fiveThousandEntriesWithPhotosListQuickly() = runBlocking<Unit> {
        // SPEC 10.4: a page of 50 among 5000 in under 100 ms (median), now with the first-photo column; one entry in
        // three has three photo rows (no files: only the query is timed, thumbnails load lazily on the card).
        val now = 1_800_000_000_000L
        val all = List(5_000) { i ->
            newEntry(
                id = Uuid7.generate(),
                entryDate = "20%02d-%02d-%02d".format(20 + i / 365 % 10, i / 28 % 12 + 1, i % 28 + 1),
                now = now + i,
                title = "Bài $i",
                body = "Hôm nay trời mưa ".repeat(20),
            )
        }
        holder.withDb { db -> db.entryDao().insertAll(all) }
        all.filterIndexed { i, _ -> i % 3 == 0 }.forEach { e ->
            repeat(3) { photos.insert(photo(Uuid7.generate(), e.id), 20) {} }
        }
        // What the screen runs (review phase-3a #15): Paging's source of the timeline, which counts the rows and then
        // reads by offset, for the first page and one deep in the list, without and with the photo filter.
        for (filter in listOf(TimelineFilter(), TimelineFilter(withPhotos = true))) {
            for (offset in listOf(null, 1_500)) {
                page(filter, offset) // warm-up
                val times = List(5) {
                    val start = System.nanoTime()
                    val rows = page(filter, offset)
                    val ms = (System.nanoTime() - start) / 1_000_000
                    assertEquals(50, rows.size)
                    assertTrue(rows.any { it.firstPhotoId != null })
                    ms
                }.sorted()
                val name = "withPhotos=${filter.withPhotos} offset=${offset ?: 0}"
                println("PERF timeline page of 50 among 5000, $name: median ${times[2]} ms, all $times")
                assertTrue(times[2] < 100, "$name took ${times[2]} ms (threshold 100 ms)")
            }
        }
    }

    private suspend fun page(filter: TimelineFilter, offset: Int?): List<EntrySummary> {
        val params = if (offset == null) {
            PagingSource.LoadParams.Refresh<Int>(null, 50, placeholdersEnabled = false)
        } else {
            PagingSource.LoadParams.Append(offset, 50, placeholdersEnabled = false)
        }
        val result = entries.timeline(filter).load(params)
        return (result as PagingSource.LoadResult.Page).data
    }
}
