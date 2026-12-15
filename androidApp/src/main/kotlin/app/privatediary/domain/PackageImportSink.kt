package app.privatediary.domain

import app.privatediary.data.wordCount
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.container.TagNames
import app.privatediary.shared.transfer.PackageSink
import java.io.InputStream

/** What an import did (shown to the user). */
data class ImportReport(
    val added: Int,
    /** Items whose id is already on the phone (also in the trash): never overwritten (SPEC 5.4). */
    val skippedExisting: Int,
    val attachments: Int,
    val tagsCreated: Int,
)

/**
 * Writes a `.pdpkg` into the diary (SPEC 5.4, phase 5d), inside the transaction of [store]: blocking, on that
 * transaction's thread. [checkpoint] runs before every write and throws when the app locked or the import was
 * cancelled, so nothing is written after that.
 *
 * - Add only: an item whose id is already in `entries` (also in the trash) is skipped with its images; never
 *   overwritten, so a package sent twice is harmless and a sender who knows an entry's id cannot change it.
 * - The phone sets what the package does not carry: `origin = 'desktop'`, `origin_device` NULL (the manifest's
 *   `device_id` is not authenticated, SPEC 5.4), `version` 1, `word_count`, not deleted. `created_at` is kept;
 *   `updated_at` too, but never later than the phone's clock [now] (review phase-5d #2: a laptop clock running
 *   ahead must not let an older copy win a later Gộp over an edit made on the phone).
 * - Tags by [TagNames.key] (trim, NFC, lower case; never SQL `COLLATE NOCASE`): an existing tag keeps its name; a
 *   new one gets a new id and the package's spelling.
 * - Images get a NEW id (an id chosen by the sender that is already on the phone must not abort the whole import)
 *   and a new file key; files are written as they arrive ([newFiles]: the caller deletes them if the transaction
 *   does not commit). Plaintext and file key are wiped as soon as they are stored.
 */
class PackageImportSink(
    private val store: RestoreStore,
    private val files: AttachmentStore,
    private val checkpoint: () -> Unit,
    private val newId: () -> String,
    /** The phone's time when the import started. */
    private val now: Long,
) : PackageSink {
    private val newFileNames = mutableListOf<String>()
    private val tagsByKey = HashMap<String, String>()
    private val imported = HashSet<String>()
    private var skipped = 0
    private var images = 0
    private var tagsCreated = 0

    /** Files written by this import. */
    val newFiles: List<String> get() = newFileNames.toList()

    fun report() = ImportReport(imported.size, skipped, images, tagsCreated)

    override fun begin(manifest: PackageManifest) {
        checkpoint()
        // The first local tag of a key wins when the phone already has two with the same key.
        store.tags().forEach { tagsByKey.putIfAbsent(TagNames.key(it.name), it.id) }
    }

    override fun item(item: OutboxItem) {
        checkpoint()
        if (store.entryUpdatedAt(item.itemId) != null) {
            skipped++
            return
        }
        val tagIds = item.tags.map(::tagId).distinct()
        store.insertEntry(item.toEntry())
        tagIds.forEach { store.link(item.itemId, it) }
        imported += item.itemId
    }

    private fun tagId(name: String): String = tagsByKey.getOrPut(TagNames.key(name)) {
        val id = newId()
        store.insertTag(BackupTag(id, name))
        tagsCreated++
        id
    }

    override fun attachment(info: PackageAttachmentInfo, data: InputStream) {
        checkpoint()
        if (info.itemId !in imported) return // its item was already on the phone
        val id = newId()
        val plaintext = readExactly(data, info.size)
        try {
            val stored = files.write(id, plaintext)
            newFileNames += stored.fileName
            try {
                checkpoint()
                store.insertAttachment(info.toBackupInfo(id), stored.fileName, stored.fileKey)
            } finally {
                stored.fileKey.wipe()
            }
        } finally {
            plaintext.wipe()
        }
        images++
    }

    override fun commit() = Unit // the caller's transaction commits once the reader returned

    override fun abort() = Unit // the caller's transaction rolls back; it deletes [newFiles]

    private fun OutboxItem.toEntry() = BackupEntry(
        id = itemId,
        entryDate = entryDate,
        tzOffsetMin = tzOffsetMin,
        createdAt = createdAt,
        updatedAt = minOf(updatedAt, now),
        title = title,
        body = body,
        mood = mood,
        isFavorite = isFavorite,
        wordCount = wordCount(title) + wordCount(body),
        origin = ORIGIN_DESKTOP,
    )

    private fun PackageAttachmentInfo.toBackupInfo(newId: String) =
        BackupAttachmentInfo(newId, itemId, kind, mime, size, sha256, width, height, position, createdAt)

    companion object {
        const val ORIGIN_DESKTOP = "desktop"
    }
}
