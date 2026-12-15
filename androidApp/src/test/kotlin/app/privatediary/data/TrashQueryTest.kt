package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.DiaryDatabase
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.11: the trash lists only entries still within their 30 days. An entry past them is gone for the user even
 * before the purge (at the next database open, or hourly) deletes the row (UI audit 2026-12-14 #24: "Còn 0 ngày").
 * Room on Robolectric's SQLite: the trash query does not need SQLCipher or FTS5.
 */
@RunWith(AndroidJUnit4::class)
class TrashQueryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private fun trashed(id: String, deletedAt: Long) = db.openHelper.writableDatabase.execSQL(
        "INSERT INTO entries (id, entry_date, tz_offset_min, created_at, updated_at, title, body, is_deleted, " +
            "deleted_at, word_count, origin) VALUES (?, '2026-11-01', 420, 1, 1, 't', 'b', 1, ?, 1, 'android')",
        arrayOf<Any?>(id, deletedAt),
    )

    @Test
    fun `the trash never lists an entry past its 30 days`() {
        val now = System.currentTimeMillis()
        trashed("recent", now - DAY_MS)
        trashed("expired", now - 31 * DAY_MS)
        val listed = runBlocking { db.trashDao().trash(TrashPolicy.purgeCutoff(now)) }.map { it.id }
        assertEquals(listOf("recent"), listed)
    }

    @Test
    fun `restoring from a trash screen left open past the 30 days brings nothing back`() {
        // Review fix-trash-purge-and-picker #7.
        val now = System.currentTimeMillis()
        trashed("expired", now - 31 * DAY_MS)
        trashed("recent", now - DAY_MS)
        val cutoff = TrashPolicy.purgeCutoff(now)
        assertEquals(0, runBlocking { db.trashDao().restore("expired", cutoff) })
        assertEquals(1, runBlocking { db.trashDao().restore("recent", cutoff) })
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
