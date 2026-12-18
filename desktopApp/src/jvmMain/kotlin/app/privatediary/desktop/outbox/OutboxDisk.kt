package app.privatediary.desktop.outbox

import app.privatediary.desktop.security.AtomicFiles
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * The files of one outbox directory. Every write is atomic ([AtomicFiles]); a missing file whose key is still in
 * the index reads as damaged ([OutboxException.Corrupted]). Holds no key itself.
 */
internal class OutboxDisk(private val dir: Path, private val options: OutboxOptions) {
    private val sodium get() = options.sodium

    fun writeIndex(index: OutboxIndex, dek: ByteArray) {
        val bytes = OutboxIndexCodec.encode(index, dek, sodium)
        AtomicFiles.write(dir.resolve(OutboxIndexCodec.FILE_NAME), bytes, options.files)
    }

    fun readIndex(dek: ByteArray): OutboxIndex {
        val file = dir.resolve(OutboxIndexCodec.FILE_NAME)
        if (!Files.exists(file)) throw OutboxException.IndexMissing()
        return OutboxIndexCodec.decode(read(file, OutboxIndexCodec.MAX_FILE_BYTES), dek, sodium)
    }

    fun writeDraft(draft: StoredDraft, key: ByteArray) {
        val bytes = DraftFiles.encodeDraft(draft, key, sodium)
        AtomicFiles.write(dir.resolve(DraftFiles.itemFileName(draft.itemId)), bytes, options.files)
    }

    fun readDraft(item: IndexItem): StoredDraft {
        val bytes = read(dir.resolve(DraftFiles.itemFileName(item.itemId)), DraftFiles.MAX_ITEM_FILE_BYTES)
        return DraftFiles.decodeDraft(bytes, item.itemId, item.key, sodium)
    }

    fun writeAttachment(itemId: String, attachmentId: String, data: ByteArray, key: ByteArray) {
        val bytes = DraftFiles.encodeAttachment(data, itemId, attachmentId, key, sodium)
        AtomicFiles.write(dir.resolve(DraftFiles.attachmentFileName(itemId, attachmentId)), bytes, options.files)
    }

    fun readAttachment(item: IndexItem, attachmentId: String): ByteArray {
        val file = dir.resolve(DraftFiles.attachmentFileName(item.itemId, attachmentId))
        val bytes = read(file, DraftFiles.MAX_ATTACHMENT_FILE_BYTES)
        return DraftFiles.decodeAttachment(bytes, item.itemId, attachmentId, item.key, sodium)
    }

    fun deleteAttachment(itemId: String, attachmentId: String) {
        options.files.delete(dir.resolve(DraftFiles.attachmentFileName(itemId, attachmentId)))
    }

    /** Deletes the draft file, then every attachment file of [itemId]. Call only once its key is out of the index. */
    fun deleteDraftFiles(itemId: String) {
        options.files.delete(dir.resolve(DraftFiles.itemFileName(itemId)))
        names(dir).mapNotNull(::attachmentOf).filter { it.first == itemId }
            .forEach { (item, att) -> deleteAttachment(item, att) }
    }

    /**
     * After a crash: deletes stale `.tmp` files, draft and attachment files whose key is not in [index] (unreadable
     * forever), and attachment files the draft does not list. Leaves unknown files and the files of a draft that
     * cannot be read (so the user still sees it as damaged).
     *
     * Best effort (SPEC 5.3; review 7e-D L5): a file that cannot be deleted or read now (held by another program,
     * read-only) is left for the next time, and never stops the outbox from opening.
     */
    fun cleanUp(index: OutboxIndex) {
        val items = index.items.associateBy { it.itemId }
        val listed = HashMap<String, Set<String>?>()
        for (name in names(dir)) {
            val itemFile = ITEM_FILE.matchEntire(name)?.groupValues?.get(1)
            val attachment = attachmentOf(name)
            val stale = when {
                name.endsWith(AtomicFiles.TMP_SUFFIX) -> true
                itemFile != null -> itemFile !in items
                attachment != null -> {
                    val item = items[attachment.first]
                    val ids = item?.let { listed.getOrPut(it.itemId) { attachmentIds(it) } }
                    item == null || ids?.contains(attachment.second) == false
                }
                else -> false
            }
            if (stale) deleteQuietly(dir.resolve(name))
        }
    }

    /** Deletes [file]; one that cannot be deleted now is tried again at the next clean-up. */
    private fun deleteQuietly(file: Path) {
        try {
            options.files.delete(file)
        } catch (expected: IOException) {
            // Left for the next clean-up (review 7e-D L5).
        }
    }

    /**
     * The attachment ids the draft lists, or null when the draft cannot be read (damaged, or not readable now: its
     * images are then kept, review 7e-D L5).
     */
    private fun attachmentIds(item: IndexItem): Set<String>? = try {
        readDraft(item).attachments.map { it.id }.toSet()
    } catch (ignored: OutboxException.Corrupted) {
        null
    } catch (ignored: IOException) {
        null
    }

}

private const val ID = "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})"
private val ITEM_FILE = Regex("^$ID\\.bin$")
private val ATTACHMENT_FILE = Regex("^$ID\\.$ID\\.bin$")

private fun names(dir: Path): List<String> =
    Files.list(dir).use { files -> files.map { it.fileName.toString() }.toList() }

private fun attachmentOf(name: String): Pair<String, String>? =
    ATTACHMENT_FILE.matchEntire(name)?.let { it.groupValues[1] to it.groupValues[2] }

/** The whole file; a missing or oversized file of a draft that still has its key is damaged. */
private fun read(file: Path, maxBytes: Int): ByteArray = try {
    AtomicFiles.readBounded(file, maxBytes) ?: throw OutboxException.Corrupted()
} catch (e: NoSuchFileException) {
    throw OutboxException.Corrupted(e)
}
