package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.sqlite.db.SimpleSQLiteQuery
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryQueries
import app.privatediary.domain.NewPhoto
import app.privatediary.domain.PhotoInsert
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 3.2, 3.4, 4.4 (phase 3a) on Robolectric's SQLite (SQLCipher is checked on the phone,
 * AttachmentDbInstrumentedTest): photos are listed in order, the 20-photo limit holds in the transaction, a photo
 * only goes to a live entry, removing deletes the row and returns its file, rows cascade with their entry.
 */
@RunWith(AndroidJUnit4::class)
class PhotoRepositoryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).build()
    private val access = object : DatabaseAccess {
        override suspend fun <T> withDb(block: suspend (DiaryDatabase) -> T): T = block(db)
    }
    private var now = 1_000L
    private val repo = PhotoRepository(access) { now }
    private val sql get() = db.openHelper.writableDatabase

    @After
    fun close() = db.close()

    private fun entry(id: String, deleted: Boolean = false) = sql.execSQL(
        "INSERT INTO entries (id, entry_date, tz_offset_min, created_at, updated_at, title, body, is_deleted, " +
            "word_count, origin) VALUES (?, '2026-12-15', 420, 1, 1, 't', 'b', ?, 1, 'android')",
        arrayOf<Any?>(id, if (deleted) 1 else 0),
    )

    private fun photo(id: String, entryId: String = "e1") =
        NewPhoto(id, entryId, "image/jpeg", "f$id", ByteArray(32) { 9 }, 100, 2560, 1920, "ab", 5) // TEST FIXTURE ONLY

    private fun count(query: String): Int = sql.query(query).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun `photos are listed in the order they were added`() = runBlocking {
        entry("e1")
        assertEquals(PhotoInsert.INSERTED, repo.insert(photo("b"), 20) {})
        assertEquals(PhotoInsert.INSERTED, repo.insert(photo("a"), 20) {})
        val listed = repo.photos("e1")
        assertEquals(listOf("b", "a"), listed.map { it.id })
        assertEquals(listOf(0, 1), listed.map { it.position })
        assertEquals("image/jpeg", listed[0].mime)
        assertEquals(2560, listed[0].width)
        assertEquals(2, repo.count("e1"))
    }

    @Test
    fun `the row holds kind, size, hash, size in pixels and the key`() = runBlocking {
        entry("e1")
        repo.insert(photo("p"), 20) {}
        sql.query("SELECT kind, size_bytes, sha256, height, created_at FROM attachments").use {
            it.moveToFirst()
            assertEquals("image", it.getString(0))
            assertEquals(100, it.getLong(1))
            assertEquals("ab", it.getString(2))
            assertEquals(1920, it.getInt(3))
            assertEquals(5, it.getLong(4))
        }
        val file = repo.file("p")
        assertEquals("fp", file?.fileName)
        assertContentEquals(ByteArray(32) { 9 }, file?.fileKey)
    }

    @Test
    fun `the 21st photo is refused in the transaction`() = runBlocking {
        entry("e1")
        repeat(20) { assertEquals(PhotoInsert.INSERTED, repo.insert(photo("p$it"), 20) {}) }
        assertEquals(PhotoInsert.FULL, repo.insert(photo("p20"), 20) {})
        assertEquals(20, repo.count("e1"))
    }

    @Test
    fun `no photo goes to a missing entry or one in the trash`() = runBlocking {
        entry("trashed", deleted = true)
        assertEquals(PhotoInsert.NO_ENTRY, repo.insert(photo("a", "trashed"), 20) {})
        assertEquals(PhotoInsert.NO_ENTRY, repo.insert(photo("b", "nowhere"), 20) {})
        assertEquals(0, count("SELECT count(*) FROM attachments"))
    }

    @Test
    fun `a failing check rolls the insert back`() = runBlocking {
        entry("e1")
        assertFailsWith<IllegalStateException> { repo.insert(photo("a"), 20) { error("locked") } }
        assertEquals(0, repo.count("e1"))
    }

    @Test
    fun `adding and removing a photo bump the entry's version`() = runBlocking {
        entry("e1")
        now = 2_000L
        repo.insert(photo("a"), 20) {}
        assertEquals(2, count("SELECT version FROM entries WHERE id = 'e1'"))
        now = 3_000L
        repo.deleteRow("a")
        assertEquals(3, count("SELECT version FROM entries WHERE id = 'e1'"))
        assertEquals(3_000, count("SELECT updated_at FROM entries WHERE id = 'e1'"))
    }

    @Test
    fun `removing deletes the row and returns its file name`() = runBlocking {
        entry("e1")
        repo.insert(photo("a"), 20) {}
        assertEquals("fa", repo.deleteRow("a"))
        assertEquals(0, repo.count("e1"))
        assertNull(repo.file("a"))
        assertNull(repo.deleteRow("a"), "a second removal finds nothing")
    }

    @Test
    fun `photo rows go with their entry`() = runBlocking {
        entry("e1")
        repo.insert(photo("a"), 20) {}
        sql.execSQL("DELETE FROM entries WHERE id = 'e1'")
        assertEquals(0, count("SELECT count(*) FROM attachments"))
    }

    @Test
    fun `the timeline names the first photo of each entry and filters by photos`() = runBlocking {
        entry("e1")
        entry("e2")
        repo.insert(photo("b"), 20) {}
        repo.insert(photo("a"), 20) {}
        val page = db.entryDao().page(50).associateBy { it.id }
        assertEquals("b", page.getValue("e1").firstPhotoId, "the photo at position 0 comes first")
        assertNull(page.getValue("e2").firstPhotoId)
        val withPhotos = sql.query(SimpleSQLiteQuery(EntryQueries.TIMELINE, arrayOf<Any?>(0, null, 1))).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("id"))) }
        }
        assertEquals(listOf("e1"), withPhotos)
    }
}
