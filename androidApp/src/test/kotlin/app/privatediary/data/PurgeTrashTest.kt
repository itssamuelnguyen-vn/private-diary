package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.backup.AttachmentSweep
import app.privatediary.data.db.DiaryDatabase
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.11, 3.4: the purge deletes an entry past its 30 days for good: its row, its photo rows (cascade), then its
 * photo files, rows first and files after. Room on Robolectric's SQLite, which has no FTS5: the search index and
 * SQLCipher are checked on the phone (DatabaseInstrumentedTest.purgedEntriesLeaveTheSearchIndex).
 */
@RunWith(AndroidJUnit4::class)
class PurgeTrashTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dir: File = Files.createTempDirectory("att").toFile()
    private val now = System.currentTimeMillis()
    private val sql get() = db.openHelper.writableDatabase

    @After
    fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private fun entry(id: String, body: String, deletedAt: Long?, isDeleted: Boolean = deletedAt != null) = sql.execSQL(
        "INSERT INTO entries (id, entry_date, tz_offset_min, created_at, updated_at, title, body, is_deleted, " +
            "deleted_at, word_count, origin) VALUES (?, '2026-11-01', 420, 1, 1, 't', ?, ?, ?, 1, 'android')",
        arrayOf<Any?>(id, body, if (isDeleted) 1 else 0, deletedAt),
    )

    private fun purge() = OpenDatabase.purgeTrash(db, TrashPolicy.purgeCutoff(now), dir)

    /** A photo row and its file, written long enough ago to be past the sweep's grace time. */
    private fun photo(id: String, entryId: String): File {
        sql.execSQL(
            "INSERT INTO attachments (id, entry_id, kind, mime, file_name, file_key, size_bytes, sha256, created_at) " +
                "VALUES (?, ?, 'image', 'image/jpeg', ?, x'00', 1, '00', 1)",
            arrayOf<Any?>(id, entryId, "f$id"),
        )
        return File(dir, "f$id.bin").apply {
            writeBytes(byteArrayOf(1))
            setLastModified(now - AttachmentSweep.GRACE_MS - 60_000)
        }
    }

    private fun count(query: String): Int = sql.query(query).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun `an expired entry goes with its photo rows and its photo files`() {
        entry("expired", "chuyenbien", now - 31 * DAY_MS)
        entry("recent", "nuibac", now - DAY_MS)
        entry("live", "songhong", null)
        val expiredFile = photo("p1", "expired")
        val recentFile = photo("p2", "recent")

        val purged = purge()

        assertTrue(purged)
        assertEquals(0, count("SELECT count(*) FROM entries WHERE id = 'expired'"))
        assertEquals(0, count("SELECT count(*) FROM attachments WHERE entry_id = 'expired'"), "photo row left")
        assertFalse(expiredFile.exists(), "the purged photo file is still on disk")
        assertTrue(recentFile.exists(), "a photo of an entry still in the trash was deleted")
        assertEquals(2, count("SELECT count(*) FROM entries"), "the recent trash entry and the live one stay")
    }

    @Test
    fun `the purge deletes only the files of the entries it purged, never other unreferenced files`() {
        // Review fix-trash-purge-and-picker #5: the hourly purge runs mid-session, where a future writer may have a
        // file on disk before its row. Only the open-time sweep deletes unreferenced files.
        entry("expired", "a", now - 31 * DAY_MS)
        val expiredFile = photo("p1", "expired")
        val unreferenced = File(dir, "stranger.bin").apply {
            writeBytes(byteArrayOf(1))
            setLastModified(now - AttachmentSweep.GRACE_MS - 60_000)
        }
        assertTrue(purge())
        assertFalse(expiredFile.exists())
        assertTrue(unreferenced.exists(), "the purge swept a file that belonged to no purged entry")
    }

    @Test
    fun `the cutoff itself is kept and one millisecond before it is purged`() {
        val cutoff = TrashPolicy.purgeCutoff(now)
        entry("at", "a", cutoff)
        entry("before", "b", cutoff - 1)
        assertTrue(purge())
        assertEquals(1, count("SELECT count(*) FROM entries WHERE id = 'at'"))
        assertEquals(0, count("SELECT count(*) FROM entries WHERE id = 'before'"))
    }

    @Test
    fun `a trashed entry without a date is treated as expired`() {
        // Review #6: is_deleted = 1 with no deleted_at (a hand-edited backup) would never be listed nor purged.
        entry("ghost", "a", null, isDeleted = true)
        val file = photo("p1", "ghost")
        assertTrue(purge())
        assertEquals(0, count("SELECT count(*) FROM entries"))
        assertFalse(file.exists())
    }

    @Test
    fun `a purge that fails deletes neither rows nor files`() {
        entry("expired", "a", now - 31 * DAY_MS)
        val file = photo("p1", "expired")
        // Stands in for a busy database or any other SQLite error during the DELETE.
        sql.execSQL("CREATE TRIGGER fail_purge BEFORE DELETE ON entries BEGIN SELECT RAISE(ABORT, 'test'); END")
        assertFalse(purge())
        assertEquals(1, count("SELECT count(*) FROM entries"))
        assertEquals(1, count("SELECT count(*) FROM attachments"))
        assertTrue(file.exists(), "a file was deleted although its row stayed")
    }

    /** An unreferenced file old enough for the sweep (past its grace time). */
    private fun stranger() = File(dir, "stranger.bin").apply {
        writeBytes(byteArrayOf(1))
        setLastModified(now - AttachmentSweep.GRACE_MS - 60_000)
    }

    @Test
    fun `the open-time sweep is skipped when the purge reports the database busy`() {
        // BACKLOG (review fix-trash-purge-and-picker #5): a busy database means another writer may have a photo file
        // on disk before its row; only the 10-minute grace time would protect it.
        entry("expired", "a", now - 31 * DAY_MS)
        photo("p1", "expired")
        val orphan = stranger()
        sql.execSQL("CREATE TRIGGER fail_purge BEFORE DELETE ON entries BEGIN SELECT RAISE(ABORT, 'test'); END")
        assertFalse(OpenDatabase.cleanUpAtOpen(db, TrashPolicy.purgeCutoff(now), dir, now))
        assertTrue(orphan.exists(), "the sweep ran although the purge was busy")
    }

    @Test
    fun `the open-time sweep runs after a purge that succeeded`() {
        entry("live", "a", null)
        val orphan = stranger()
        assertTrue(OpenDatabase.cleanUpAtOpen(db, TrashPolicy.purgeCutoff(now), dir, now))
        assertFalse(orphan.exists(), "an orphan file older than the grace time stayed")
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
