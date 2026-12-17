package app.privatediary.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The diary database (SPEC 3). Schema version 1 already held every table of SPEC 3.2, so later phases need no
 * migration for them; version 2 adds the timeline index. Migrations are hand-written and tested ([DiaryMigrations],
 * SPEC 3.1); no destructive fallback.
 */
@Database(
    entities = [
        EntryEntity::class,
        TagEntity::class,
        EntryTagEntity::class,
        AttachmentEntity::class,
        TemplateEntity::class,
        SecureSettingEntity::class,
        SyncPeerEntity::class,
        ReceivedItemEntity::class,
    ],
    version = DiaryDatabase.VERSION,
    exportSchema = true,
)
abstract class DiaryDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao

    abstract fun tagDao(): TagDao

    abstract fun trashDao(): TrashDao

    abstract fun searchDao(): SearchDao

    abstract fun insightsDao(): InsightsDao

    abstract fun templateDao(): TemplateDao

    abstract fun secureSettingDao(): SecureSettingDao

    abstract fun backupDao(): BackupDao

    abstract fun attachmentDao(): AttachmentDao

    /**
     * SPEC 3.3: FTS5 with external content (entries, by rowid) and diacritics removed, kept in sync by 3 triggers.
     * Room cannot declare FTS5, so it is created here (and in every migration that touches entries). The exported
     * schema JSON does not show it; [FTS_SQL] is the reference. Never VACUUM: it may renumber the implicit rowids
     * the index points to (run `INSERT INTO entries_fts(entries_fts) VALUES('rebuild')` if ever needed).
     */
    object Fts : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            FTS_SQL.forEach(db::execSQL)
        }
    }

    companion object {
        /** The schema version (SPEC 3.1); also written into backups (`schema_version`, SPEC 7.1). */
        const val VERSION = 2

        val FTS_SQL = listOf(
            "CREATE VIRTUAL TABLE entries_fts USING fts5(title, body, content='entries', content_rowid='rowid', " +
                "tokenize='unicode61 remove_diacritics 2')",
            "CREATE TRIGGER entries_fts_ai AFTER INSERT ON entries BEGIN " +
                "INSERT INTO entries_fts(rowid, title, body) VALUES (new.rowid, new.title, new.body); END",
            "CREATE TRIGGER entries_fts_ad AFTER DELETE ON entries BEGIN " +
                "INSERT INTO entries_fts(entries_fts, rowid, title, body) " +
                "VALUES ('delete', old.rowid, old.title, old.body); END",
            "CREATE TRIGGER entries_fts_au AFTER UPDATE OF title, body ON entries BEGIN " +
                "INSERT INTO entries_fts(entries_fts, rowid, title, body) " +
                "VALUES ('delete', old.rowid, old.title, old.body); " +
                "INSERT INTO entries_fts(rowid, title, body) VALUES (new.rowid, new.title, new.body); END",
        )
    }
}
