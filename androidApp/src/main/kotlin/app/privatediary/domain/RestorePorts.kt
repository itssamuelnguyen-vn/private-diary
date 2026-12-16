package app.privatediary.domain

import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSink
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.InputStream

/*
 * Ports of a restore (SPEC 7.5, phase 4b-3), behind interfaces so the rules run in JVM tests (no libsodium, no
 * SQLCipher there): the `shared` reader, the database in ONE transaction, the encrypted attachment files.
 */

/** Gộp (merge) or Thay thế (replace everything), SPEC 7.5 step 4. */
enum class RestoreMode { MERGE, REPLACE }

/** A backup whose first pass (full check) succeeded; holds its key. Security: [close] wipes it. */
interface OpenedBackup : AutoCloseable {
    val summary: BackupSummary
}

/** The display settings kept outside the database (SPEC 3.5): theme and language, by their backup names. */
interface DisplayOutside {
    /** Only what was chosen or is in force; the language when the app has one of its own. */
    suspend fun read(): Map<String, String>

    /** Applies [values]; names it does not know are ignored. */
    suspend fun apply(values: Map<String, String>)
}

/** The `shared` reader (SPEC 7.2: two passes over the same file). Blocking. */
interface RestoreReader {
    /** Pass 1: decrypts and checks everything. Throws `BackupException` (WrongPassword, Corrupted, ...). */
    fun open(input: InputStream, secret: BackupSecret): OpenedBackup

    /** Pass 2: the same file again into [sink], `commit` only at the very end. Throws `BackupException`. */
    fun read(input: InputStream, opened: OpenedBackup, sink: BackupSink)

    /** The salt of the password wrap, from the header only (to count tries of the app password, SPEC 4.2). */
    fun passwordSalt(input: InputStream): ByteArray
}

/** A local tag, as merging needs it. */
data class LocalTag(val id: String, val name: String) {
    override fun toString() = "LocalTag(id=$id)"
}

/**
 * The diary tables inside the restore transaction. Blocking, on the thread of that transaction; any error rolls the
 * whole restore back. Never touches sync_peers or received_items, and settings_secure only through [putDisplaySetting]
 * and [removeSetting].
 */
interface RestoreStore {
    fun tags(): List<LocalTag>

    fun insertTag(tag: BackupTag)

    /** Inserts [template] unless one with its id exists (that one stays). */
    fun insertTemplateIfMissing(template: BackupTemplate)

    /** `updated_at` of entry [id], or null when there is none. */
    fun entryUpdatedAt(id: String): Long?

    /**
     * Deletes entry [id]; its tag links and attachment rows go with it (ON DELETE CASCADE). Returns the file names of
     * those attachments.
     */
    fun deleteEntry(id: String): List<String>

    fun insertEntry(entry: BackupEntry)

    fun link(entryId: String, tagId: String)

    /** [fileKey] is copied into the row; the caller wipes its array. */
    fun insertAttachment(info: BackupAttachmentInfo, fileName: String, fileKey: ByteArray)

    /** Replace: deletes every entry (with links and attachment rows), tag and template. Returns every file name. */
    fun clearDiary(): List<String>

    /** Sets one of the display settings of the database (`BackupSettingKeys.IN_DATABASE`); any other key is refused. */
    fun putDisplaySetting(key: String, value: String)

    /** Removes a settings_secure value inside the transaction (the restore marker). */
    fun removeSetting(key: String)
}

/** Runs restores in one database transaction. */
interface RestoreTransactions {
    /** Runs [block] in ONE transaction, committed only if it returns. Throws `SessionLockedException` when locked. */
    suspend fun <T> inTransaction(block: (RestoreStore) -> T): T

    /** No entry, tag or template: a restore has nothing to merge with or replace. */
    suspend fun diaryIsEmpty(): Boolean
}

/** One attachment file written by a restore: its random name and its new file key (SPEC 6.4). */
class StoredAttachment(val fileName: String, val fileKey: ByteArray) {
    override fun toString() = "StoredAttachment(fileName=$fileName)"
}

/** The encrypted attachment files (SPEC 3.4, 6.4). Blocking. */
interface AttachmentStore {
    /** Encrypts [plaintext] (not wiped here) under a new key into a new file. The caller wipes the key. */
    fun write(attachmentId: String, plaintext: ByteArray): StoredAttachment

    /** Deletes the file; true when it is gone. Never throws. */
    fun delete(fileName: String): Boolean
}
