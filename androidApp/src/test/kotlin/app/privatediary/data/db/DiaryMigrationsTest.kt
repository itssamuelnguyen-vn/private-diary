package app.privatediary.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Schema migrations (SPEC 3.1) on the JVM with Robolectric's SQLite: a version 1 database built from the exported
 * schema 1.json is opened by Room with [DiaryMigrations.ALL], as the app opens it, and Room checks the result against
 * the current entities. FTS5 and SQLCipher are left to the phone test (DiaryMigrationInstrumentedTest, with
 * MigrationTestHelper), which also searches after the migration.
 */
@RunWith(AndroidJUnit4::class)
class DiaryMigrationsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun deleteDatabase() {
        context.deleteDatabase(NAME)
    }

    /** Creates the database as schema [version] describes it (tables, indexes, Room's identity), then [fill]. */
    private fun createVersion(version: Int, fill: SQLiteDatabase.() -> Unit = {}) {
        val schema = JSONObject(File(SCHEMAS, "$version.json").readText()).getJSONObject("database")
        val path = context.getDatabasePath(NAME).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
            db.fill()
        }
    }

    private fun SQLiteDatabase.insertEntry(id: String, date: String, deleted: Boolean) {
        execSQL(
            "INSERT INTO entries (id, entry_date, tz_offset_min, created_at, updated_at, title, body, is_deleted, " +
                "deleted_at, word_count, origin) VALUES (?, ?, 420, 1, 1, 'tiêu đề', 'nội dung', ?, ?, 3, 'android')",
            arrayOf<Any?>(id, date, if (deleted) 1 else 0, if (deleted) 2L else null),
        )
    }

    /** Opens the file as the app does (DatabaseHolder): Room runs the migrations, then validates the schema. */
    private fun <T> openWithRoom(block: (SupportSQLiteDatabase) -> T): T {
        val room = Room.databaseBuilder(context, DiaryDatabase::class.java, NAME)
            .addMigrations(*DiaryMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            return block(room.openHelper.writableDatabase)
        } finally {
            room.close()
        }
    }

    private fun SupportSQLiteDatabase.indexesOfEntries(): Set<String> =
        query("PRAGMA index_list('entries')").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }

    @Test
    // Short name: Robolectric puts it in the database path, which Windows limits to 260 characters.
    fun `1 to 2 keeps entries, timeline index replaces is_deleted`() {
        createVersion(1) {
            insertEntry("a", "2026-01-01", deleted = false)
            insertEntry("b", "2026-02-01", deleted = false)
            insertEntry("c", "2026-03-01", deleted = true)
        }
        openWithRoom { db ->
            assertEquals(2, db.version)
            val rows = db.query("SELECT id, is_deleted, deleted_at FROM entries ORDER BY id").use { c ->
                buildList { while (c.moveToNext()) add("${c.getString(0)} ${c.getInt(1)} ${c.getLong(2)}") }
            }
            assertEquals(listOf("a 0 0", "b 0 0", "c 1 2"), rows)
            val indexes = db.indexesOfEntries()
            assertTrue("idx_entries_timeline" in indexes, "$indexes")
            assertFalse("idx_entries_deleted" in indexes, "$indexes")
            assertTrue("idx_entries_date" in indexes, "kept: date filters without is_deleted need it")
            assertTrue("idx_entries_updated" in indexes, "$indexes")
        }
    }

    @Test
    fun `after the migration the timeline queries read the index in order and sort nothing`() {
        createVersion(1)
        openWithRoom { db ->
            for ((name, query) in timelineQueries()) {
                val plan = db.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN ${query.sql}", query.args)).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("detail"))) }
                }
                assertTrue(plan.none { "TEMP B-TREE" in it }, "$name sorts: $plan")
                assertTrue(plan.any { "idx_entries_timeline" in it }, "$name does not use the index: $plan")
            }
        }
    }

    private class Query(val sql: String, val args: Array<Any?>)

    private fun timelineQueries() = listOf(
        "timeline" to Query(EntryQueries.TIMELINE, arrayOf(0, null, 0)),
        "timeline, favourites" to Query(EntryQueries.TIMELINE, arrayOf(1, null, 0)),
        "timeline, with photos" to Query(EntryQueries.TIMELINE, arrayOf(0, null, 1)),
        "page" to Query(EntryQueries.PAGE, arrayOf(50)),
        "pageAfter" to Query(EntryQueries.PAGE_AFTER, arrayOf("2026-01-01", 1L, "a", 50)),
    )

    private companion object {
        const val NAME = "migration-test.db"
        val SCHEMAS = File("schemas/app.privatediary.data.db.DiaryDatabase")
    }
}
