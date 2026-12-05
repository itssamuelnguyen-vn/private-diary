package app.privatediary.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Hand-written schema migrations (SPEC 3.1), each tested on the JVM (DiaryMigrationsTest) and on the phone
 * (DiaryMigrationInstrumentedTest); never a destructive fallback. A migration only touching indexes leaves the
 * entries_fts table and its triggers as they are (DiaryDatabase.Fts).
 */
object DiaryMigrations {
    /**
     * 1 → 2: the timeline index (SPEC 3.2, 10.4). Pages were read through idx_entries_deleted and then sorted in a temp
     * B-tree, all 5,000 entries for every page (110 ms on the phone). idx_entries_timeline follows the ORDER BY of
     * [EntryQueries.TIMELINE], [EntryQueries.PAGE] and [EntryQueries.PAGE_AFTER] exactly. It replaces
     * idx_entries_deleted, whose only column is its first one; idx_entries_date stays for date filters without
     * is_deleted. The SQL is the createSql of schemas/2.json.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `idx_entries_timeline` ON `entries` " +
                    "(`is_deleted` ASC, `entry_date` DESC, `created_at` DESC, `id` DESC)",
            )
            db.execSQL("DROP INDEX IF EXISTS `idx_entries_deleted`")
        }
    }

    /** Every migration, for Room.databaseBuilder(...).addMigrations. */
    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
