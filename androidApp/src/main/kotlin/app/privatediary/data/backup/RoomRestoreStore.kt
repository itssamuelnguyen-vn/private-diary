package app.privatediary.data.backup

import android.content.ContentValues
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.privatediary.data.DatabaseHolder
import app.privatediary.domain.LocalTag
import app.privatediary.domain.RestoreStore
import app.privatediary.domain.RestoreTransactions
import app.privatediary.shared.backup.BackupSettingKeys
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate

/**
 * Restores run in ONE SQLCipher transaction (SPEC 7.5 step 5): the `shared` reader is blocking, so the whole second
 * pass runs on one IO thread inside `beginTransactionNonExclusive`/`endTransaction` of the open database, with plain
 * SQL (no suspend DAO inside, which could move to another thread). The lock waits for it like for any running query
 * ([DatabaseHolder.withDb]); the restore itself stops at its next read or write once the app locks.
 */
class RoomRestoreTransactions(private val holder: DatabaseHolder) : RestoreTransactions {
    override suspend fun <T> inTransaction(block: (RestoreStore) -> T): T = holder.withDb { db ->
        val sql = db.openHelper.writableDatabase
        sql.beginTransactionNonExclusive()
        val result = try {
            block(RoomRestoreStore(sql)).also { sql.setTransactionSuccessful() }
        } finally {
            sql.endTransaction()
        }
        // Plain SQL bypasses Room: tell the open screens (timeline, tags) that the tables changed.
        db.invalidationTracker.refreshAsync()
        result
    }

    override suspend fun diaryIsEmpty(): Boolean = holder.withDb { db ->
        db.query(EMPTY_SQL, emptyArray()).use { it.moveToFirst() && it.getInt(0) == 0 }
    }

    private companion object {
        const val EMPTY_SQL = "SELECT (SELECT count(*) FROM entries) + (SELECT count(*) FROM tags) + " +
            "(SELECT count(*) FROM templates)"
    }
}

/** The diary tables of SPEC 3.2, inside the restore transaction. */
internal class RoomRestoreStore(private val db: SupportSQLiteDatabase) : RestoreStore {
    override fun tags(): List<LocalTag> = db.query("SELECT id, name FROM tags").use { c ->
        buildList { while (c.moveToNext()) add(LocalTag(c.getString(0), c.getString(1))) }
    }

    override fun insertTag(tag: BackupTag) {
        db.insertOrFail("tags", ContentValues().apply {
            put("id", tag.id)
            put("name", tag.name)
            put("color", tag.color)
        })
    }

    override fun insertTemplateIfMissing(template: BackupTemplate) {
        val exists = db.query("SELECT 1 FROM templates WHERE id = ?", arrayOf(template.id)).use { it.moveToFirst() }
        if (!exists) db.insertOrFail("templates", ContentValues().apply {
            put("id", template.id)
            put("name", template.name)
            put("body", template.body)
            put("position", template.position)
        })
    }

    override fun entryUpdatedAt(id: String): Long? =
        db.query("SELECT updated_at FROM entries WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }

    override fun deleteEntry(id: String): List<String> {
        val files = db.firstColumn("SELECT file_name FROM attachments WHERE entry_id = ?", arrayOf(id))
        db.delete("entries", "id = ?", arrayOf(id))
        return files
    }

    override fun insertEntry(entry: BackupEntry) {
        db.insertOrFail("entries", ContentValues().apply {
            put("id", entry.id)
            put("entry_date", entry.entryDate)
            put("tz_offset_min", entry.tzOffsetMin)
            put("created_at", entry.createdAt)
            put("updated_at", entry.updatedAt)
            put("title", entry.title)
            put("body", entry.body)
            put("mood", entry.mood)
            put("is_favorite", entry.isFavorite)
            put("is_deleted", entry.isDeleted)
            put("deleted_at", entry.deletedAt)
            put("word_count", entry.wordCount)
            put("origin", entry.origin)
            put("origin_device", entry.originDevice)
            put("version", entry.version)
        })
    }

    override fun link(entryId: String, tagId: String) {
        db.insertOrFail("entry_tags", ContentValues().apply {
            put("entry_id", entryId)
            put("tag_id", tagId)
        })
    }

    override fun insertAttachment(info: BackupAttachmentInfo, fileName: String, fileKey: ByteArray) {
        db.insertOrFail("attachments", ContentValues().apply {
            put("id", info.id)
            put("entry_id", info.entryId)
            put("kind", info.kind)
            put("mime", info.mime)
            put("file_name", fileName)
            put("file_key", fileKey) // copied by SQLite; the caller wipes its array
            put("size_bytes", info.size)
            put("width", info.width)
            put("height", info.height)
            put("sha256", info.sha256)
            put("position", info.position)
            put("created_at", info.createdAt)
        })
    }

    override fun clearDiary(): List<String> {
        val files = db.firstColumn("SELECT file_name FROM attachments", emptyArray())
        // entry_tags and attachments go with their entries (ON DELETE CASCADE); the FTS index by its trigger.
        db.delete("entries", null, null)
        db.delete("tags", null, null)
        db.delete("templates", null, null)
        return files
    }

    override fun putDisplaySetting(key: String, value: String) {
        // The last guard: a backup never writes a key, a security setting or a folder into this phone.
        val allowed = key in BackupSettingKeys.IN_DATABASE && BackupSettingKeys.isAllowed(key, value)
        require(allowed) { "not a display setting" }
        db.delete("settings_secure", "`key` = ?", arrayOf(key))
        db.insertOrFail("settings_secure", ContentValues().apply {
            put("key", key)
            put("value", value)
        })
    }

    override fun removeSetting(key: String) {
        db.delete("settings_secure", "`key` = ?", arrayOf(key))
    }
}

/** Any conflict fails the restore (and rolls it back): never a silent overwrite. */
private fun SupportSQLiteDatabase.insertOrFail(table: String, values: ContentValues) {
    if (insert(table, SQLiteDatabase.CONFLICT_ABORT, values) == -1L) throw SQLException("Not inserted: $table")
}

private fun SupportSQLiteDatabase.firstColumn(sql: String, args: Array<Any?>): List<String> =
    query(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
