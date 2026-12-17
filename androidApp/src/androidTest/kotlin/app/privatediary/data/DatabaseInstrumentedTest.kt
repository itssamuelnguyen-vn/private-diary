package app.privatediary.data

import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.db.EntryQueries
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.Autosaver
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sodium
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 2a data layer on the phone (SPEC 3, 6.2, 6.6, 10.2): a real SQLCipher file in its own test database, a
 * session of its own (not the app's), and the same wiring as production ([installDataLayer]).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseInstrumentedTest {
    private val fileName = "test-" + Uuid7.generate() + ".db"
    private var now = 1_800_000_000_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder
    private lateinit var entries: EntryRepository
    private lateinit var tags: TagRepository
    private lateinit var registry: AutosaveRegistry
    private lateinit var dek: ByteArray

    private fun newDek() = Sodium.primitives.randomBytes(32)

    private fun build(s: SessionManager) {
        session = s
        holder = DatabaseHolder(TestApp.context, s, fileName = fileName, clock = { now })
        entries = EntryRepository(holder, clock = { now })
        tags = TagRepository(holder)
        registry = AutosaveRegistry()
        installDataLayer(s, registry, holder)
    }

    private fun unlock(key: ByteArray = dek) {
        session.open(key.copyOf(), session.lockGeneration())
    }

    private fun lockAndWait() {
        session.lock()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
    }

    @Before
    fun setUp() {
        dek = newDek()
        build(SessionManager())
        unlock()
        holder.createEmpty() // as onboarding does: a missing database is never created implicitly (SPEC 6.2)
    }

    @After
    fun tearDown() {
        scope.cancel()
        lockAndWait()
        TestApp.context.deleteDatabase(fileName)
    }

    private fun dbFile(): File = TestApp.context.getDatabasePath(fileName)

    // --- Encryption (SPEC 6.2, 10.2) ---

    @Test
    fun fileOnDiskIsNotPlainSqliteAndOpensWithNoOtherKey() = runBlocking<Unit> {
        entries.create(title = "bí mật", body = "nội dung riêng tư")
        lockAndWait()
        val header = dbFile().inputStream().use { it.readNBytes(16) }
        assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray()), "the file is plain SQLite")
        assertFailsWith<SQLiteException> {
            PlainSQLiteDatabase.openDatabase(dbFile().path, null, PlainSQLiteDatabase.OPEN_READONLY).use {
                it.rawQuery("SELECT count(*) FROM sqlite_master", null).use { c -> c.moveToFirst() }
            }
        }
        // Another DEK (another diary): the file cannot be opened.
        build(SessionManager())
        unlock(newDek())
        assertFailsWith<Exception> { holder.withDb { it.entryDao().count() } }
        lockAndWait()
        // The right DEK still opens it.
        build(SessionManager())
        unlock()
        assertEquals(1, holder.withDb { it.entryDao().count() })
    }

    @Test
    fun sqlcipherSettingsAndFts5() = runBlocking<Unit> {
        holder.withDb { db ->
            val c = db.query("PRAGMA cipher_memory_security", emptyArray())
            c.use { assertTrue(it.moveToFirst()); assertEquals("1", it.getString(0)) }
            val options = db.query("PRAGMA compile_options", emptyArray()).use {
                buildList { while (it.moveToNext()) add(it.getString(0)) }
            }
            assertTrue("ENABLE_FTS5" in options, "SPEC 3.3: SQLCipher must have FTS5")
        }
    }

    // --- Entries, tags, trash (SPEC 3.1, 3.2, 4.11) ---

    @Test
    fun createReadUpdateKeepsVersionWordCountAndTimes() = runBlocking<Unit> {
        val created = entries.create(title = "Ngày đầu", body = "Hôm nay trời đẹp")
        assertEquals(1, created.version)
        // SPEC 3.2: word_count counts the title and the body (2 + 4), as the editor and the desktop show it.
        assertEquals(6, created.wordCount)
        assertEquals("android", created.origin)
        now += 5_000
        entries.save(created.toDraft().copy(body = "Hôm nay trời đẹp quá", mood = 4, isFavorite = true))
        val read = assertNotNull(entries.get(created.id))
        assertEquals("Hôm nay trời đẹp quá", read.body)
        assertEquals(2, read.version)
        assertEquals(7, read.wordCount)
        assertEquals(4, read.mood)
        assertTrue(read.isFavorite)
        assertEquals(created.createdAt, read.createdAt)
        assertEquals(now, read.updatedAt)
    }

    @Test
    fun tagsAreCaseInsensitiveAndFollowTheirEntry() = runBlocking<Unit> {
        val e = entries.create(title = "t", body = "b")
        val work = tags.getOrCreate("Công việc")
        assertEquals(work.id, tags.getOrCreate("công VIỆC").id, "same name, other case: same tag")
        val home = tags.getOrCreate("Nhà")
        tags.attach(e.id, work.id)
        tags.attach(e.id, home.id)
        tags.attach(e.id, home.id) // twice: no duplicate
        assertEquals(setOf("Công việc", "Nhà"), tags.tagsOf(e.id).map { it.name }.toSet())
        tags.detach(e.id, home.id)
        assertEquals(listOf("Công việc"), tags.tagsOf(e.id).map { it.name })
        entries.moveToTrash(e.id)
        entries.deleteForever(e.id)
        assertEquals(0, holder.withDb { it.tagDao().links() }, "entry_tags rows cascade with the entry")
        assertEquals(2, tags.all().size, "the tags themselves stay")
    }

    @Test
    fun softDeleteRestoreAndDeleteForever() = runBlocking<Unit> {
        val a = entries.create(title = "a", body = "")
        val b = entries.create(title = "b", body = "")
        entries.moveToTrash(a.id)
        assertEquals(listOf(b.id), entries.page(limit = 50).map { it.id })
        assertEquals(listOf(a.id), entries.trash().map { it.id })
        assertNotNull(entries.get(a.id)?.deletedAt)
        entries.restore(a.id)
        assertEquals(setOf(a.id, b.id), entries.page(limit = 50).map { it.id }.toSet())
        assertNull(entries.get(a.id)?.deletedAt)
        // Only an entry in the trash is deleted for good; another one is left alone, without an error (#110: a second
        // tap on "Xoá vĩnh viễn" must not crash).
        entries.deleteForever(a.id)
        assertNotNull(entries.get(a.id), "an entry outside the trash is not deleted")
        assertNull(entries.get(a.id)?.deletedAt)
        entries.moveToTrash(a.id)
        entries.deleteForever(a.id)
        assertNull(entries.get(a.id))
    }

    @Test
    fun trashIsPurgedAfterThirtyDaysWhenTheDatabaseOpens() = runBlocking<Unit> {
        val old = entries.create(title = "old", body = "")
        val recent = entries.create(title = "recent", body = "")
        entries.moveToTrash(old.id)
        now += 29L * DAY_MS
        entries.moveToTrash(recent.id)
        now += 2L * DAY_MS // old: 31 days in the trash; recent: 2 days
        lockAndWait()
        unlock()
        holder.withDb { } // opening runs the purge
        assertNull(entries.get(old.id))
        assertNotNull(entries.get(recent.id))
    }

    @Test
    fun purgedEntriesLeaveTheSearchIndexAndTheTrash() = runBlocking<Unit> {
        val old = entries.create(title = "chuyenbien", body = "quahan")
        val recent = entries.create(title = "nuibac", body = "conhan")
        entries.moveToTrash(old.id)
        now += 29L * DAY_MS
        entries.moveToTrash(recent.id)
        now += 2L * DAY_MS
        // Past its 30 days but not purged yet (the hourly purge has not run): already gone from the trash list.
        assertEquals(listOf(recent.id), entries.trash().map { it.id })
        lockAndWait()
        unlock()
        holder.withDb { } // opening runs the purge
        assertEquals(1, holder.withDb { it.searchDao().ftsRows() }, "the purged entry's FTS row is gone")
        entries.restore(recent.id)
        assertTrue(entries.search("chuyenbien").isEmpty(), "a purged entry can still be found by search")
        assertEquals(listOf(recent.id), entries.search("nuibac").map { it.id })
    }

    /**
     * The bundled SQLCipher overwrites freed pages by default (found on the phone, 2026-12-17); the owner wants it on
     * (2026-12-15). Freed pages are encrypted with the database key either way.
     */
    @Test
    fun secureDeleteIsOn() = runBlocking<Unit> {
        holder.withDb { db ->
            db.query("PRAGMA secure_delete", emptyArray()).use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
        }
    }

    /**
     * SPEC 4.11 (BACKLOG secure_delete): after a delete for good, the FTS index is merged and the WAL emptied, so the
     * deleted text lingers neither in old index segments nor in WAL pages. The time it takes is printed (PERF).
     */
    @Test
    fun deletingForGoodMergesTheIndexAndEmptiesTheWal() = runBlocking<Unit> {
        val e = entries.create(title = "Bí mật", body = "một câu riêng tư")
        repeat(20) { entries.create(title = "Bài $it", body = "nội dung $it") }
        entries.moveToTrash(e.id)
        val wal = TestApp.context.getDatabasePath(fileName).resolveSibling("$fileName-wal")
        val start = System.nanoTime()
        entries.deleteForever(e.id)
        val ms = (System.nanoTime() - start) / 1_000_000
        println("PERF deleteForever with optimize and WAL truncate: $ms ms")
        assertEquals(0L, wal.length(), "the WAL is emptied")
        assertTrue(entries.search("rieng tu").isEmpty())
        val secure = holder.withDb { db ->
            db.query("SELECT v FROM entries_fts_config WHERE k = 'secure-delete'", emptyArray()).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
        }
        assertEquals(1, secure, "FTS5 removes the words of deleted entries at once")
        entries.deleteForever(e.id) // a second tap on the same entry does nothing
    }

    // --- Full-text search (SPEC 3.3) ---

    @Test
    fun ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics() = runBlocking<Unit> {
        val e = entries.create(title = "Nhật ký", body = "Một ngày bình thường")
        assertEquals(listOf(e.id), entries.search("nhat ky").map { it.id }, "'nhat ky' finds 'nhật ký'")
        assertEquals(listOf(e.id), entries.search("binh thuong").map { it.id })
        entries.save(e.toDraft().copy(title = "Sổ tay", body = "Đi biển"))
        assertTrue(entries.search("nhat ky").isEmpty(), "the old text is gone from the index")
        assertEquals(listOf(e.id), entries.search("di bien").map { it.id })
        entries.moveToTrash(e.id)
        assertTrue(entries.search("di bien").isEmpty(), "trashed entries are not found")
        entries.restore(e.id)
        entries.moveToTrash(e.id)
        entries.deleteForever(e.id)
        assertEquals(0, holder.withDb { it.searchDao().ftsRows() }, "the delete trigger cleaned the index")
    }

    @Test
    fun searchWithoutTheStrokeFindsTheLetterD() = runBlocking<Unit> {
        // unicode61 removes diacritics but đ/Đ is a letter of its own: the index stores "đuong" (phone, 2026-12-05).
        val lower = entries.create(title = "", body = "con đường")
        val upper = entries.create(title = "ĐƯỜNG LỚN", body = "")
        val both = setOf(lower.id, upper.id)
        assertEquals(both, entries.search("duong").map { it.id }.toSet(), "'duong' finds 'đường' and 'ĐƯỜNG'")
        assertEquals(both, entries.search("DUONG").map { it.id }.toSet())
        assertEquals(both, entries.search("đường").map { it.id }.toSet())
        assertEquals(listOf(upper.id), entries.search("duong lon").map { it.id })
    }

    @Test
    fun searchInputIsNotFtsSyntax() = runBlocking<Unit> {
        entries.create(title = "a", body = "c++ \"quoted\" OR NOT")
        // Characters that are FTS5 operators must not throw.
        for (q in listOf("\"", "c++", "OR", "NOT", "*", "a AND", "(", "title:x", "")) entries.search(q)
        // The largest MATCH the app builds (10 words of 50 characters, 8 strings each) is valid FTS5.
        assertTrue(entries.search(List(20) { "d".repeat(60) }.joinToString(" ")).isEmpty())
    }

    // --- Lock (SPEC 6.6, 10.2) ---

    @Test
    fun afterLockEveryQueryIsRefused() = runBlocking<Unit> {
        entries.create(title = "x", body = "y")
        session.lock()
        assertFailsWith<SessionLockedException> { entries.page(limit = 50) }
        assertTrue(session.awaitCleanup(5_000))
        assertFailsWith<SessionLockedException> { holder.withDb { it.entryDao().count() } }
        assertFalse(holder.isOpen())
    }

    @Test
    fun textTypedJustBeforeTheLockIsSaved() = runBlocking<Unit> {
        val e = entries.create(title = "", body = "")
        val saver = Autosaver<EntryDraft>(scope) { entries.save(it) }
        registry.register(saver)
        val typed = "Chữ gõ ngay trước khi tắt màn hình"
        saver.edit(e.toDraft().copy(body = typed)) // no flush, the 2 s debounce has not fired
        lockAndWait()
        unlock()
        assertEquals(typed, entries.get(e.id)?.body)
    }

    @Test
    fun lockWhileWritingLeavesConsistentData() = runBlocking<Unit> {
        val e = entries.create(title = "", body = "")
        val lastSaved = AtomicInteger(-1)
        val writer = scope.launch {
            var i = 0
            while (true) {
                val n = i++
                runCatching { entries.save(e.toDraft().copy(body = "v$n")) }.onSuccess { lastSaved.set(n) }
            }
        }
        Thread.sleep(300)
        lockAndWait()
        writer.cancel()
        unlock()
        // The stored body is a complete save: the last acknowledged one, or the one in flight when the lock came.
        val stored = assertNotNull(entries.get(e.id)).body.removePrefix("v").toInt()
        val last = lastSaved.get()
        assertTrue(stored == last || stored == last + 1, "stored v$stored, last acknowledged v$last")
    }

    @Test
    fun lockThenUnlockAtOnceWaitsForTheCleanupAndWorks() = runBlocking<Unit> {
        val e = entries.create(title = "t", body = "before")
        repeat(5) {
            session.lock()
            unlock() // no wait: the next query waits for the previous cleanup
            assertEquals("before", entries.get(e.id)?.body)
        }
    }

    /** Starts a write transaction through [db] that stays open until [release] completes. */
    private fun CoroutineScope.writeHeldOpen(
        db: DatabaseHolder,
        id: String,
        body: String,
        inside: CompletableDeferred<Unit>,
        release: CompletableDeferred<Unit>,
    ) = async {
        db.withDb { d ->
            d.withTransaction {
                val current = assertNotNull(d.entryDao().get(id))
                d.entryDao().update(current.copy(body = body))
                inside.complete(Unit)
                release.await()
            }
        }
    }

    @Test
    fun lockDuringAWriteWaitsForItAndTheNextUnlockWorks() = runBlocking<Unit> {
        // SPEC 6.6: closing under a running transaction left its connection holding the write lock, and the next
        // unlock failed with "database is locked" (phone, 2026-12-05).
        val e = entries.create(title = "t", body = "before")
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val write = scope.writeHeldOpen(holder, e.id, "during", inside, release)
        inside.await()
        session.lock()
        delay(300) // the cleanup has reached the close step
        assertFalse(session.awaitCleanup(0), "the close waits for the running write")
        release.complete(Unit)
        write.await()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
        unlock()
        assertEquals("during", entries.get(e.id)?.body)
        entries.save(assertNotNull(entries.get(e.id)).toDraft().copy(body = "after"))
        assertEquals("after", entries.get(e.id)?.body)
    }

    @Test
    fun aWriteThatOutlivesTheLockDoesNotHoldTheLockBack() = runBlocking<Unit> {
        // The wait is bounded: the lock always closes the database and wipes the DEK (SPEC 6.6).
        val e = entries.create(title = "t", body = "before")
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val write = scope.writeHeldOpen(holder, e.id, "during", inside, release)
        inside.await()
        val start = System.nanoTime()
        session.lock()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
        assertTrue((System.nanoTime() - start) / 1_000_000 < 4_000, "the close waited too long")
        assertFalse(holder.isOpen())
        assertFailsWith<SessionLockedException> { session.withDek { } }
        release.complete(Unit)
        runCatching { write.await() }
    }

    @Test
    fun aTrashPurgeThatCannotRunDoesNotFailTheUnlock() = runBlocking<Unit> {
        val e = entries.create(title = "t", body = "kept")
        lockAndWait()
        // Another connection to the same file holds the write lock while this session opens the database.
        val otherSession = SessionManager()
        otherSession.open(dek.copyOf(), otherSession.lockGeneration())
        val other = DatabaseHolder(TestApp.context, otherSession, fileName = fileName, clock = { now })
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val write = scope.writeHeldOpen(other, e.id, "kept", inside, release)
        try {
            inside.await()
            unlock()
            assertEquals("kept", entries.get(e.id)?.body, "the unlock opens the database, the purge waits for later")
        } finally {
            release.complete(Unit)
            write.await()
            other.close()
            otherSession.lock()
        }
    }

    @Test
    fun everyConnectionWaitsForABusyDatabase() = runBlocking<Unit> {
        val timeout = holder.withDb { db ->
            db.query("PRAGMA busy_timeout", emptyArray()).use { assertTrue(it.moveToFirst()); it.getLong(0) }
        }
        assertEquals(DatabaseHolder.BUSY_TIMEOUT_MS, timeout)
    }

    // --- Performance (owner's threshold for phase 2a) ---

    @Test
    fun timelineQueriesReadTheIndexInOrderAndSortNothing() = runBlocking<Unit> {
        // SPEC 10.4, schema 2: before idx_entries_timeline every page sorted all entries in a temp B-tree.
        val queries = listOf(
            "timeline" to SimpleSQLiteQuery("EXPLAIN QUERY PLAN ${EntryQueries.TIMELINE}", arrayOf<Any?>(0, null)),
            "page" to SimpleSQLiteQuery("EXPLAIN QUERY PLAN ${EntryQueries.PAGE}", arrayOf<Any?>(50)),
            "pageAfter" to SimpleSQLiteQuery(
                "EXPLAIN QUERY PLAN ${EntryQueries.PAGE_AFTER}",
                arrayOf<Any?>("2026-01-01", 1L, "a", 50),
            ),
        )
        holder.withDb { db ->
            for ((name, query) in queries) {
                val plan = db.query(query).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
                }
                println("PLAN $name: $plan")
                assertTrue(plan.none { "TEMP B-TREE" in it }, "$name sorts: $plan")
                assertTrue(plan.any { "idx_entries_timeline" in it }, "$name does not use the index: $plan")
            }
        }
    }

    @Test
    fun fiveThousandEntriesListQuickly() = runBlocking<Unit> {
        val bodies = listOf("Hôm nay trời mưa", "Đi làm về muộn", "Gặp lại bạn cũ", "Đọc xong cuốn sách")
        holder.withDb { db ->
            db.entryDao().insertAll(
                List(5_000) { i ->
                    newEntry(
                        id = Uuid7.generate(),
                        entryDate = "20%02d-%02d-%02d".format(20 + i / 365 % 10, i / 28 % 12 + 1, i % 28 + 1),
                        now = now + i,
                        title = "Bài $i",
                        body = bodies[i % bodies.size].repeat(20),
                    )
                },
            )
        }
        entries.page(limit = 50) // warm-up
        val times = List(5) {
            val start = System.nanoTime()
            val first = entries.page(limit = 50)
            val second = entries.page(after = first.last(), limit = 50)
            assertEquals(50, first.size)
            assertEquals(50, second.size)
            assertTrue(second.first().entryDate <= first.last().entryDate)
            (System.nanoTime() - start) / 2_000_000
        }.sorted()
        val median = times[2]
        println("PERF list page of 50 among 5000: median ${median} ms, all $times")
        assertTrue(median < 100, "list page took $median ms (threshold 100 ms)")
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
