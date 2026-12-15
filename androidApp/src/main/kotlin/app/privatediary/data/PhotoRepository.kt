package app.privatediary.data

import androidx.room.withTransaction
import app.privatediary.data.db.AttachmentEntity
import app.privatediary.domain.NewPhoto
import app.privatediary.domain.PhotoFile
import app.privatediary.domain.PhotoInfo
import app.privatediary.domain.PhotoInsert
import app.privatediary.domain.PhotoStore

/**
 * The `attachments` rows of the photos (SPEC 3.2, 3.4; phase 3a). Every call runs through [db] and fails with
 * `SessionLockedException` while locked. The 20-photo limit is checked in the insert transaction. Adding or removing
 * a photo bumps the entry's `updated_at` and `version` in the same transaction (it changes the entry).
 */
class PhotoRepository(
    private val db: DatabaseAccess,
    private val clock: () -> Long = System::currentTimeMillis,
) : PhotoStore {
    override suspend fun photos(entryId: String): List<PhotoInfo> = db.withDb { d ->
        d.attachmentDao().photos(entryId).map {
            PhotoInfo(it.id, it.entryId, it.mime, it.width, it.height, it.position)
        }
    }

    override suspend fun count(entryId: String): Int = db.withDb { it.attachmentDao().count(entryId) }

    override suspend fun insert(photo: NewPhoto, max: Int, check: () -> Unit): PhotoInsert = db.withDb { d ->
        d.withTransaction {
            check()
            val dao = d.attachmentDao()
            when {
                dao.liveEntry(photo.entryId) == 0 -> PhotoInsert.NO_ENTRY
                dao.count(photo.entryId) >= max -> PhotoInsert.FULL
                else -> {
                    dao.insert(photo.toEntity(dao.nextPosition(photo.entryId)))
                    dao.touchEntry(photo.entryId, clock())
                    PhotoInsert.INSERTED
                }
            }
        }
    }

    override suspend fun deleteRow(id: String): String? = db.withDb { d ->
        d.withTransaction {
            val dao = d.attachmentDao()
            dao.ref(id)?.let { ref ->
                dao.delete(id)
                dao.touchEntry(ref.entryId, clock())
                ref.fileName
            }
        }
    }

    override suspend fun file(id: String): PhotoFile? =
        db.withDb { it.attachmentDao().file(id) }?.let { PhotoFile(it.fileName, it.fileKey) }

    private fun NewPhoto.toEntity(position: Int) = AttachmentEntity(
        id = id,
        entryId = entryId,
        kind = KIND_IMAGE,
        mime = mime,
        fileName = fileName,
        fileKey = fileKey,
        sizeBytes = sizeBytes,
        width = width,
        height = height,
        sha256 = sha256,
        position = position,
        createdAt = createdAt,
    )

    private companion object {
        const val KIND_IMAGE = "image"
    }
}
