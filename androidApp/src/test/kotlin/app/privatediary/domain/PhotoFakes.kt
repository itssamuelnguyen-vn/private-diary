package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState

/** In-memory `attachments` rows, with the transaction rules of the real store (check first, limit, live entry). */
class FakePhotoStore(private val session: SessionManager) : PhotoStore {
    val liveEntries = mutableSetOf<String>()
    val rows = linkedMapOf<String, NewPhoto>()

    /** Copies of the keys at insert time (the caller wipes its array afterwards). */
    val keys = mutableMapOf<String, ByteArray>()
    var beforeInsert: () -> Unit = {}

    private fun requireUnlocked() {
        if (session.state.value != SessionState.Unlocked) throw SessionLockedException()
    }

    override suspend fun photos(entryId: String): List<PhotoInfo> {
        requireUnlocked()
        return rows.values.filter { it.entryId == entryId }.mapIndexed { i, p ->
            PhotoInfo(p.id, p.entryId, p.mime, p.width, p.height, i)
        }
    }

    override suspend fun count(entryId: String): Int {
        requireUnlocked()
        return rows.values.count { it.entryId == entryId }
    }

    override suspend fun insert(photo: NewPhoto, max: Int, check: () -> Unit): PhotoInsert {
        requireUnlocked()
        beforeInsert()
        check()
        return when {
            photo.entryId !in liveEntries -> PhotoInsert.NO_ENTRY
            rows.values.count { it.entryId == photo.entryId } >= max -> PhotoInsert.FULL
            else -> {
                rows[photo.id] = photo
                keys[photo.id] = photo.fileKey.copyOf()
                PhotoInsert.INSERTED
            }
        }
    }

    override suspend fun deleteRow(id: String): String? {
        requireUnlocked()
        return rows.remove(id)?.fileName
    }

    override suspend fun file(id: String): PhotoFile? {
        requireUnlocked()
        val row = rows[id] ?: return null
        return PhotoFile(row.fileName, checkNotNull(keys[id]).copyOf())
    }

    /** Fills entry [entryId] with [n] photos (no files). */
    fun prefill(entryId: String, n: Int) {
        repeat(n) { i ->
            rows["old$entryId$i"] = NewPhoto(
                "old$entryId$i", entryId, "image/jpeg", "f$entryId$i", ByteArray(32), 1, 1, 1, "00", 0,
            )
        }
    }
}

/** Encrypted files kept in memory: [plaintexts] records what each file would hold once decrypted. */
class FakeFiles : AttachmentStore {
    val plaintexts = linkedMapOf<String, ByteArray>()
    val deleted = mutableListOf<String>()
    var afterWrite: () -> Unit = {}
    private var next = 0

    override fun write(attachmentId: String, plaintext: ByteArray): StoredAttachment {
        val name = "file${next++}"
        plaintexts[name] = plaintext.copyOf()
        try {
            afterWrite()
        } catch (e: java.io.IOException) {
            plaintexts.remove(name) // as AttachmentFiles: a file not written completely is deleted
            throw e
        }
        return StoredAttachment(name, ByteArray(32) { 7 }) // TEST FIXTURE ONLY — not a real secret
    }

    override fun delete(fileName: String): Boolean {
        deleted += fileName
        return plaintexts.remove(fileName) != null
    }
}
