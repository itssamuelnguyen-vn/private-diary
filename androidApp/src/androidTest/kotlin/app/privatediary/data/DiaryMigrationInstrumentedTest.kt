package app.privatediary.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.TestApp
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.DiaryMigrations
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.wipe
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Schema migration 1 → 2 (SPEC 3.1) on the phone: the real SQLCipher file, keyed as the app keys it, with the FTS5
 * table and its triggers. MigrationTestHelper builds version 1 from schemas/1.json, migrates and validates against
 * 2.json; then the app's own DatabaseHolder opens the file and searches it.
 */
@RunWith(AndroidJUnit4::class)
class DiaryMigrationInstrumentedTest {
    private val fileName = "test-" + Uuid7.generate() + ".db"
    private val dek = Sodium.primitives.randomBytes(32)
    private val key = run {
        System.loadLibrary("sqlcipher")
        DatabaseHolder.rawKeyLiteral(dek.copyOf()) { Kdf().derive(it, KdfContext.SQLCIPHER) }
    }

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DiaryDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory(key),
    )

    @After
    fun tearDown() {
        TestApp.context.deleteDatabase(fileName)
        key.wipe()
        dek.wipe()
    }

    private fun SupportSQLiteDatabase.insertEntry(id: String, date: String, title: String, deleted: Boolean = false) {
        execSQL(
            "INSERT INTO entries (id, entry_date, tz_offset_min, created_at, updated_at, title, body, is_deleted, " +
                "deleted_at, word_count, origin) VALUES (?, ?, 420, 1, 1, ?, 'nội dung', ?, ?, 3, 'android')",
            arrayOf<Any?>(id, date, title, if (deleted) 1 else 0, if (deleted) 2L else null),
        )
    }

    private fun SupportSQLiteDatabase.count(sql: String): Int = query(sql).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun version1To2KeepsEntriesAndTheFullTextIndexAndSearchStillWorks() = runBlocking<Unit> {
        helper.createDatabase(fileName, 1).use { db ->
            // Version 1 as the app created it: Room's tables from 1.json, plus the FTS5 table and triggers.
            DiaryDatabase.FTS_SQL.forEach(db::execSQL)
            db.insertEntry("01a3185c-5000-7000-8000-000000000001", "2026-01-01", "Nhật ký")
            db.insertEntry("01a3185c-5000-7000-8000-000000000002", "2026-02-01", "Con đường")
            db.insertEntry("01a3185c-5000-7000-8000-000000000003", "2026-03-01", "Đã xoá", deleted = true)
        }
        // validateDroppedTables = false: entries_fts and its shadow tables live outside Room's schema on purpose (SPEC
        // 3.3), and the helper would report them as "unexpected". Every Room table and index is still validated; the
        // FTS table is checked by the assertions below.
        helper.runMigrationsAndValidate(fileName, 2, false, DiaryMigrations.MIGRATION_1_2).use { db ->
            assertEquals(3, db.count("SELECT count(*) FROM entries"))
            assertEquals(3, db.count("SELECT count(*) FROM entries_fts_docsize"), "the FTS index is untouched")
            assertEquals(1, db.count("SELECT count(*) FROM entries_fts WHERE entries_fts MATCH '\"nhat\"'"))
            val indexes = db.query("PRAGMA index_list('entries')").use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
            }
            assertTrue("idx_entries_timeline" in indexes, "$indexes")
            assertFalse("idx_entries_deleted" in indexes, "$indexes")
        }
        // The app opens the migrated file with the same DEK and searches it.
        val session = SessionManager()
        session.open(dek.copyOf(), session.lockGeneration())
        val holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
        installDataLayer(session, AutosaveRegistry(), holder)
        val entries = EntryRepository(holder)
        try {
            assertEquals(listOf("01a3185c-5000-7000-8000-000000000001"), entries.search("nhat ky").map { it.id })
            assertEquals(listOf("01a3185c-5000-7000-8000-000000000002"), entries.search("duong").map { it.id })
            assertEquals(
                listOf("01a3185c-5000-7000-8000-000000000002", "01a3185c-5000-7000-8000-000000000001"),
                entries.page(limit = 50).map { it.id },
                "newest first, the trashed entry left out",
            )
        } finally {
            session.lock()
            assertTrue(session.awaitCleanup(5_000))
        }
    }

    @Test
    fun theAppOpensAVersion1FileAndMigratesItItself() = runBlocking<Unit> {
        helper.createDatabase(fileName, 1).use { db ->
            DiaryDatabase.FTS_SQL.forEach(db::execSQL)
            db.insertEntry("01a3185c-5000-7000-8000-000000000001", "2026-01-01", "Nhật ký")
        }
        val session = SessionManager()
        session.open(dek.copyOf(), session.lockGeneration())
        val holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
        installDataLayer(session, AutosaveRegistry(), holder)
        try {
            val version = holder.withDb { it.openHelper.writableDatabase.version }
            assertEquals(2, version)
            val found = EntryRepository(holder).search("nhat").map { it.id }
            assertEquals(listOf("01a3185c-5000-7000-8000-000000000001"), found)
        } finally {
            session.lock()
            assertTrue(session.awaitCleanup(5_000))
        }
    }
}
