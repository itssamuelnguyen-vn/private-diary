package app.privatediary.data.backup

import app.privatediary.data.DatabaseHolder
import app.privatediary.domain.BackupProblemLookup

/** Looks up what a backup problem names, in the diary (SPEC 7.1). Only for the screen that tells the user. */
class RoomBackupProblems(private val holder: DatabaseHolder) : BackupProblemLookup {
    override suspend fun tagName(tagId: String): String? =
        holder.withDb { db -> db.tagDao().all().firstOrNull { it.id == tagId }?.name }

    override suspend fun photoEntry(attachmentId: String): Pair<String, String>? = holder.withDb { db ->
        val attachment = db.backupDao().attachment(attachmentId)
        try {
            attachment?.entryId?.let { db.entryDao().get(it) }?.let { it.entryDate to it.title }
        } finally {
            attachment?.fileKey?.fill(0)
        }
    }
}
