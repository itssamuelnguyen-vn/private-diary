package app.privatediary.domain

import app.privatediary.data.TrashPolicy
import app.privatediary.shared.backup.BackupSettingKeys
import app.privatediary.shared.backup.BackupSink
import app.privatediary.shared.container.TagNames
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.IOException
import java.io.InputStream

/** What a restore did (shown to the user). */
data class RestoreReport(
    val added: Int,
    val replaced: Int,
    val keptLocal: Int,
    val attachments: Int,
    val settingsSkipped: Int,
    /** Entries that were in the trash past their 30 days (SPEC 4.11): never restored, nor their photos. */
    val expiredSkipped: Int = 0,
    /** Display settings taken from the backup. */
    val settingsApplied: Int = 0,
)

/**
 * Writes a backup into the diary (SPEC 7.5, decision G of the 4b plan), inside the transaction of [store]: blocking,
 * on that transaction's thread. [checkpoint] runs before every write and throws when the app locked or the restore
 * was cancelled, so nothing is written after that.
 *
 * - [RestoreMode.REPLACE]: every entry, tag, template and image row is deleted first, then the backup is written.
 * - [RestoreMode.MERGE]: entries by id; the backup's entry replaces the local one (with its tags and images) only
 *   when its `updated_at` is newer, else the local one stays and the backup's images of it are skipped. A backup tag
 *   whose id exists locally, or whose name has the same [TagNames.key] as a local tag, is that local tag (the local
 *   name stays); local templates stay.
 * - Display settings (owner, 2026-12-16): [RestoreMode.REPLACE] takes the backup's, and what the backup does not
 *   carry stays as it is here; [RestoreMode.MERGE] keeps this phone's ([RestoreReport.settingsSkipped] counts them).
 *   Those kept outside the database are only listed ([outsideSettings]): the caller applies them after the commit.
 *
 * Image files are written as they arrive ([newFiles]: the caller deletes them if the transaction does not commit);
 * the files of replaced images are only listed ([oldFiles]: the caller deletes them after the commit). An image's
 * plaintext and its new file key are wiped as soon as they are stored.
 */
class RestoreSink(
    private val store: RestoreStore,
    private val files: AttachmentStore,
    private val mode: RestoreMode,
    private val checkpoint: () -> Unit,
    /** Entries trashed before this time are past their 30 days ([TrashPolicy.purgeCutoff]): skipped. */
    private val trashCutoff: Long,
) : BackupSink {
    private var expiredSkipped = 0
    private val newFileNames = mutableListOf<String>()
    private val oldFileNames = mutableListOf<String>()
    private val tagIds = HashMap<String, String>()
    private val localTagsByKey = HashMap<String, String>()
    private val localTagIds = HashSet<String>()
    private val restoredEntries = HashSet<String>()
    private var added = 0
    private var replaced = 0
    private var keptLocal = 0
    private var images = 0
    private var settingsSkipped = 0
    private var settingsApplied = 0

    /** The theme and the language of the backup, for after the commit; empty for a merge. */
    var outsideSettings: Map<String, String> = emptyMap()
        private set

    /** Files written by this restore. */
    val newFiles: List<String> get() = newFileNames.toList()

    /** Files of the images this restore replaced: delete them once it committed. */
    val oldFiles: List<String> get() = oldFileNames.toList()

    fun report() =
        RestoreReport(added, replaced, keptLocal, images, settingsSkipped, expiredSkipped, settingsApplied)

    override fun begin(manifest: BackupManifest) {
        checkpoint()
        if (mode == RestoreMode.REPLACE) {
            oldFileNames += store.clearDiary()
        }
        store.tags().forEach { tag ->
            localTagIds += tag.id
            localTagsByKey.putIfAbsent(TagNames.key(tag.name), tag.id)
        }
    }

    override fun tag(tag: BackupTag) {
        checkpoint()
        val key = TagNames.key(tag.name)
        val local = if (tag.id in localTagIds) tag.id else localTagsByKey[key]
        if (local != null) {
            tagIds[tag.id] = local
        } else {
            store.insertTag(tag)
            tagIds[tag.id] = tag.id
            localTagIds += tag.id
            localTagsByKey[key] = tag.id
        }
    }

    override fun template(template: BackupTemplate) {
        checkpoint()
        store.insertTemplateIfMissing(template)
    }

    override fun settings(settings: BackupSettings) {
        checkpoint()
        // The reader has dropped everything else already; asked again here, where it is written.
        val allowed = settings.values.filter { (key, value) -> BackupSettingKeys.isAllowed(key, value) }
        if (mode == RestoreMode.MERGE) {
            settingsSkipped = allowed.size
            return
        }
        allowed.filterKeys { it in BackupSettingKeys.IN_DATABASE }.forEach(store::putDisplaySetting)
        outsideSettings = allowed.filterKeys { it in BackupSettingKeys.OUTSIDE_DATABASE }
        settingsApplied = allowed.size
    }

    override fun entry(entry: BackupEntry) {
        checkpoint()
        // SPEC 4.11: an entry deleted for good on this phone must not come back with a backup. Its photos are skipped
        // too, as for any entry not in [restoredEntries]. A trashed entry with no date counts as expired (review #6).
        if (entry.isDeleted && (entry.deletedAt ?: Long.MIN_VALUE) < trashCutoff) {
            expiredSkipped++
            return
        }
        val localUpdatedAt = store.entryUpdatedAt(entry.id)
        when {
            localUpdatedAt == null -> added++
            entry.updatedAt > localUpdatedAt -> {
                oldFileNames += store.deleteEntry(entry.id)
                replaced++
            }
            else -> {
                keptLocal++
                return
            }
        }
        store.insertEntry(entry)
        // The reader checked that every tag of an entry is in tags.json (SPEC 7.1), so each one is mapped.
        entry.tagIds.distinct().forEach { store.link(entry.id, tagIds.getValue(it)) }
        restoredEntries += entry.id
    }

    override fun attachment(info: BackupAttachmentInfo, data: InputStream) {
        checkpoint()
        if (info.entryId !in restoredEntries) return // its entry stayed local
        val plaintext = readExactly(data, info.size)
        try {
            val stored = files.write(info.id, plaintext)
            newFileNames += stored.fileName
            try {
                checkpoint()
                store.insertAttachment(info, stored.fileName, stored.fileKey)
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
}

/**
 * Reads the image into one array of its declared size (the reader checked it is at most 32 MiB), so no growing
 * buffer leaves copies of the plaintext behind (review 4b-3/4b-4 #13e). The reader checks the size and SHA-256
 * itself; a stream that ends early is an error here. The array is wiped on failure.
 */
internal fun readExactly(data: InputStream, size: Long): ByteArray {
    val plaintext = ByteArray(Math.toIntExact(size))
    var read = 0
    try {
        while (read < plaintext.size) {
            val n = data.read(plaintext, read, plaintext.size - read)
            if (n < 0) throw IOException("Image shorter than its declared size")
            read += n
        }
    } catch (e: IOException) {
        plaintext.wipe()
        throw e
    }
    return plaintext
}
