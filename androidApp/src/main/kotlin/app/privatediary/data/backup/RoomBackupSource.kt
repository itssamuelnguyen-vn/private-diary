package app.privatediary.data.backup

import app.privatediary.data.DatabaseHolder
import app.privatediary.data.db.AttachmentEntity
import app.privatediary.data.db.BackupDao
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryEntity
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSource
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.runBlocking

/**
 * The diary as a backup source (SPEC 7.1), read from Room while the writer runs (on an IO thread, so the blocking
 * calls here are fine). Every read is its own short query ([DatabaseHolder.withDb]): a lock never waits for the
 * whole backup, and the next read after it throws `SessionLockedException`, which stops the backup. Entries come
 * page by page; an image is decrypted only when the writer asks for it and is wiped when the writer closes it.
 *
 * `settings.json` holds the display settings only ([BackupSettingsSource]).
 */
class RoomBackupSource(
    private val holder: DatabaseHolder,
    private val files: AttachmentFiles,
    private val appVersion: String,
    private val now: () -> Long,
    private val display: BackupSettingsSource,
) : BackupSource {
    private fun <T> query(block: suspend (BackupDao) -> T): T = runBlocking { holder.withDb { block(it.backupDao()) } }

    override fun manifest(): BackupManifest {
        val infos = query { it.attachmentInfos() }
        val counts = BackupCounts(
            entries = query { it.entryCount() },
            tags = tags().size,
            templates = templates().size,
            attachments = infos.size,
        )
        return BackupManifest(
            schemaVersion = DiaryDatabase.VERSION,
            appVersion = appVersion,
            createdAt = now(),
            counts = counts,
            attachments = infos.map {
                BackupAttachmentInfo(
                    it.id, it.entryId, it.kind, it.mime, it.sizeBytes, it.sha256, it.width, it.height, it.position,
                    it.createdAt,
                )
            },
        )
    }

    override fun tags(): List<BackupTag> =
        runBlocking { holder.withDb { db -> db.tagDao().all() } }.map { BackupTag(it.id, it.name, it.color) }

    override fun templates(): List<BackupTemplate> =
        query { it.templates() }.map { BackupTemplate(it.id, it.name, it.body, it.position) }

    override fun settings(): BackupSettings = runBlocking { display.read() }

    override fun entries(): Sequence<BackupEntry> = sequence {
        // Image ids by entry, in the manifest's order (entry, position, id); ids only, no key.
        val images = query { it.attachmentInfos() }.groupBy({ it.entryId }, { it.id })
        var after = ""
        while (true) {
            val page = query { it.entriesAfter(after, PAGE) }
            if (page.isEmpty()) break
            val tags = query { dao -> dao.tagLinks(page.map { it.id }) }.groupBy({ it.entryId }, { it.tagId })
            page.forEach { yield(it.toBackup(tags[it.id].orEmpty(), images[it.id].orEmpty())) }
            after = page.last().id
        }
    }

    /**
     * A photo that is gone or damaged is named by its id (`BackupException.AttachmentMismatch`): the app then tells
     * which entry holds it, so the user can remove it (SPEC 7.1). A lock still stops the backup as such.
     */
    override fun openAttachment(id: String): InputStream {
        val image = query { it.attachment(id) }?.let(::readImage) ?: throw BackupException.AttachmentMismatch(id)
        return WipingInputStream(image)
    }

    /**
     * The photo, or null when its file is gone or damaged. Another read error (the storage this time) goes up as it is:
     * trying again may work, it is not the user's to fix.
     */
    private fun readImage(row: AttachmentEntity): ByteArray? = try {
        files.read(row.fileName, row.id, row.fileKey)
    } catch (expected: AttachmentLostException) {
        null
    } catch (expected: CryptoException) {
        null
    } finally {
        row.fileKey.wipe()
    }

    private fun EntryEntity.toBackup(tagIds: List<String>, attachmentIds: List<String>) = BackupEntry(
        id = id, entryDate = entryDate, tzOffsetMin = tzOffsetMin, createdAt = createdAt, updatedAt = updatedAt,
        title = title, body = body, mood = mood, isFavorite = isFavorite, isDeleted = isDeleted, deletedAt = deletedAt,
        wordCount = wordCount, origin = origin, originDevice = originDevice, version = version,
        tagIds = tagIds.sorted(), attachmentIds = attachmentIds,
    )

    private companion object {
        const val PAGE = 200
    }
}

/** A stream over an image held in memory; closing it wipes the image (the writer closes it once read). */
private class WipingInputStream(private val bytes: ByteArray) : ByteArrayInputStream(bytes) {
    override fun close() {
        bytes.wipe()
        super.close()
    }
}
