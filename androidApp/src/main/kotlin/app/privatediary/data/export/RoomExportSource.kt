package app.privatediary.data.export

import app.privatediary.data.DatabaseHolder
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.db.BackupDao
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntryEntity
import app.privatediary.domain.ExportEntry
import app.privatediary.domain.ExportPhoto
import app.privatediary.domain.ExportSource
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import kotlinx.coroutines.runBlocking

/**
 * The diary for an export, read like a backup (RoomBackupSource): every read is a short query of its own, so a lock
 * never waits for the whole export, and the next read after it is refused. The trash and the templates are left out.
 */
class RoomExportSource(private val holder: DatabaseHolder, private val files: AttachmentFiles) : ExportSource {
    private fun <T> query(block: suspend (DiaryDatabase) -> T): T = runBlocking { holder.withDb { block(it) } }

    override fun entries(): Sequence<ExportEntry> = sequence {
        val photos = query { photosOf(it.backupDao()) }
        val names = query { db -> db.tagDao().all() }.associate { it.id to it.name }
        var after = ""
        while (true) {
            val page = query { it.backupDao().entriesAfter(after, PAGE) }
            if (page.isEmpty()) break
            val live = page.filterNot { it.isDeleted }
            val links = query { it.backupDao().tagLinks(live.map(EntryEntity::id)) }
            val tags = links.groupBy({ it.entryId }, { it.tagId })
            live.forEach { e ->
                yield(e.export(tags[e.id].orEmpty().mapNotNull(names::get).sorted(), photos[e.id].orEmpty()))
            }
            after = page.last().id
        }
    }

    override fun entry(id: String): ExportEntry? {
        val e = query { it.entryDao().get(id) }?.takeUnless { it.isDeleted } ?: return null
        val tags = query { it.tagDao().tagsOf(id) }.map { it.name }.sorted()
        return e.export(tags, query { photosOf(it.backupDao()) }[id].orEmpty())
    }

    /** By entry, in the order the app shows them. */
    private suspend fun photosOf(dao: BackupDao): Map<String, List<ExportPhoto>> =
        dao.attachmentInfos().groupBy({ it.entryId }, { ExportPhoto(it.id, it.mime) })

    override fun photo(id: String): ByteArray {
        val row = query { it.backupDao().attachment(id) } ?: throw IOException("Photo not found")
        return try {
            files.read(row.fileName, row.id, row.fileKey)
        } finally {
            row.fileKey.wipe()
        }
    }

    private fun EntryEntity.export(tags: List<String>, photos: List<ExportPhoto>) =
        ExportEntry(entryDate, title, body, mood, isFavorite, tags, photos)

    private companion object {
        const val PAGE = 200
    }
}
