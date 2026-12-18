package app.privatediary.desktop.outbox

import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.PackageWriter
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * The encrypted outbox of the desktop (SPEC 5.3, 6.5): `outbox/index.bin` (DEK_desktop) holds the device identity
 * and one random key per draft; each draft is `<item_id>.bin` and its images `<item_id>.<att_id>.bin`, encrypted
 * with that draft's key. No plaintext ever reaches the disk.
 *
 * Write order, so a crash at any step loses no saved draft (each write is atomic):
 * - new draft: draft file, then index (a crash between leaves an orphan file without key, deleted at next open);
 * - discard: index without the key (crypto-shredding), then the files;
 * - new image: image file, then draft file; removed image: draft file, then image file.
 *
 * The DEK is borrowed: the session owns and wipes it after [close]. [close] wipes every draft key and the device
 * secret key; any later call throws [OutboxException.Closed]. All calls are serialized, so closing waits for a write
 * in progress and a write never runs with wiped keys.
 */
// TooManyFunctions: one public function per outbox operation of SPEC 5.3; file work lives in OutboxDisk.
@Suppress("TooManyFunctions")
class OutboxStore private constructor(
    val directory: Path,
    private val dek: ByteArray,
    private var index: OutboxIndex,
    private val options: OutboxOptions,
) : AutoCloseable {
    private val disk = OutboxDisk(directory, options)
    private val writer = PackageWriter(options.sodium)
    private var closed = false

    /** Drafts already discarded (their key is gone) whose files a delete failed to remove: ids only. */
    private val leftovers = LinkedHashSet<String>()

    /** Images already removed from their draft whose file a delete failed to remove: (item id, attachment id). */
    private val leftoverImages = LinkedHashSet<Pair<String, String>>()

    /** The device identity (public part only). */
    val identity: DeviceIdentity
        @Synchronized get() {
            checkOpen()
            return DeviceIdentity(index.deviceId, index.deviceName, index.publicKey)
        }

    /** Every draft, newest first; a draft whose file cannot be read is listed as damaged. */
    @Synchronized
    fun list(): List<DraftSummary> {
        checkOpen()
        return index.items.sortedByDescending { it.itemId }.map { item ->
            try {
                val d = disk.readDraft(item)
                val c = d.content
                DraftSummary(
                    item.itemId, item.state, false, c.entryDate, c.title, d.updatedAt, d.attachments.size,
                    excerpt = DraftExcerpt.of(c.body),
                    tags = c.tags,
                    wordCount = wordCount(c.title) + wordCount(c.body),
                )
            } catch (ignored: OutboxException.Corrupted) {
                DraftSummary(item.itemId, item.state, true, "", "", 0, 0)
            }
        }
    }

    /** A new draft in state [DraftState.DRAFT]. Throws [OutboxException.InvalidDraft], TooManyDrafts, TooLarge. */
    @Synchronized
    fun newDraft(content: DraftContent): Draft {
        checkOpen()
        if (index.items.size >= options.maxDrafts) throw OutboxException.TooManyDrafts()
        val id = options.newId()
        val now = options.nowMillis()
        val draft = StoredDraft(id, now, now, 1, checked(id, content, now, now), emptyList())
        val key = options.sodium.randomBytes(KEY_BYTES)
        var done = false
        try {
            disk.writeDraft(draft, key)
            writeIndex(index.withItems(index.items + IndexItem(id, key, DraftState.DRAFT)))
            done = true
        } finally {
            if (!done) key.wipe()
        }
        return draft.toDraft(DraftState.DRAFT)
    }

    /** Throws [OutboxException.NotFound], or [OutboxException.Corrupted] for a damaged draft. */
    @Synchronized
    fun load(itemId: String): Draft {
        val item = item(itemId)
        return disk.readDraft(item).toDraft(item.state)
    }

    /** Replaces the content of a draft (autosave, SPEC 5.2); the revision grows by one. */
    @Synchronized
    fun save(itemId: String, content: DraftContent): Draft {
        val item = item(itemId)
        val old = disk.readDraft(item)
        val now = maxOf(options.nowMillis(), old.updatedAt + 1)
        val draft = StoredDraft(
            itemId, old.createdAt, now, old.revision + 1, checked(itemId, content, old.createdAt, now), old.attachments,
        )
        disk.writeDraft(draft, item.key)
        return draft.toDraft(item.state)
    }

    /**
     * Adds an image already re-encoded by the caller (rotation, size, no EXIF: phase 5c, SPEC 4.4): JPEG or WebP,
     * at most [MAX_ATTACHMENT_BYTES], at most [MAX_ATTACHMENTS_PER_DRAFT] per draft. [data] stays the caller's.
     */
    @Synchronized
    fun addAttachment(itemId: String, data: ByteArray, mime: String, width: Int?, height: Int?): DraftAttachment {
        val item = item(itemId)
        val old = disk.readDraft(item)
        checkAttachment(old, data, mime, width, height)
        val now = maxOf(options.nowMillis(), old.updatedAt + 1)
        val attachment = DraftAttachment(
            id = options.newId(), mime = mime, size = data.size.toLong(), sha256 = sha256Hex(data),
            width = width, height = height, position = (old.attachments.maxOfOrNull { it.position } ?: -1) + 1,
            createdAt = now,
        )
        disk.writeAttachment(itemId, attachment.id, data, item.key)
        disk.writeDraft(old.changed(now, old.attachments + attachment), item.key)
        return attachment
    }

    /** The plaintext image; the caller wipes it. Throws [OutboxException.NotFound] or Corrupted. */
    @Synchronized
    fun readAttachment(itemId: String, attachmentId: String): ByteArray {
        val item = item(itemId)
        if (disk.readDraft(item).attachments.none { it.id == attachmentId }) throw OutboxException.NotFound()
        return disk.readAttachment(item, attachmentId)
    }

    /**
     * Removes an image: the draft file without it, then its file. Once the draft file is written the image is
     * removed: a file a delete fails to remove is deleted again at the next discard, at [close], or at the next open.
     * Throws [OutboxException.NotFound] if the draft or the image is not there.
     */
    @Synchronized
    fun removeAttachment(itemId: String, attachmentId: String) {
        val item = item(itemId)
        val old = disk.readDraft(item)
        if (old.attachments.none { it.id == attachmentId }) throw OutboxException.NotFound()
        val now = maxOf(options.nowMillis(), old.updatedAt + 1)
        disk.writeDraft(old.changed(now, old.attachments.filter { it.id != attachmentId }), item.key)
        leftoverImages += itemId to attachmentId
        deleteLeftovers()
    }

    /** Draft → Ready (SPEC 5.3: will be sent; still editable). */
    @Synchronized
    fun markReady(itemId: String) = setState(itemId, DraftState.READY)

    /** Ready → Draft. */
    @Synchronized
    fun backToDraft(itemId: String) = setState(itemId, DraftState.DRAFT)

    /**
     * Destroys a draft (SPEC 5.3): its key leaves `index.bin` (atomic rewrite) and is wiped, then its files are
     * deleted. Copies of the files that survive anywhere (SSD remnants) can no longer be decrypted. Once the index is
     * written the draft is destroyed: files a delete fails to remove are not an error, they are deleted again at the
     * next discard, at [close], or at the next open. Throws (the draft kept) only when the index cannot be written.
     */
    @Synchronized
    fun discard(itemId: String) {
        val item = item(itemId)
        writeIndex(index.withItems(index.items.filter { it.itemId != itemId }))
        item.key.wipe()
        leftovers += itemId
        deleteLeftovers()
    }

    /** Throws [OutboxException.InvalidDeviceName]. */
    @Synchronized
    fun renameDevice(name: String) {
        checkOpen()
        val normalized = DeviceNames.normalize(name) ?: throw OutboxException.InvalidDeviceName()
        writeIndex(index.withName(normalized))
    }

    /** Deletes the files leftover drafts still have, if possible; wipes the keys (not the borrowed DEK). Idempotent. */
    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            deleteLeftovers()
        } finally {
            index.items.forEach { it.key.wipe() }
            index.secretKey.wipe()
        }
    }

    override fun toString(): String = "OutboxStore(***)"

    /** Every Ready draft with its revision, for an export (SPEC 5.4). */
    @Synchronized
    internal fun readyDrafts(): List<Draft> {
        checkOpen()
        return index.items.filter { it.state == DraftState.READY }.sortedBy { it.itemId }
            .map { disk.readDraft(it).toDraft(it.state) }
    }

    /** State and revision of [itemId] now, or null if it is gone or damaged. */
    @Synchronized
    internal fun version(itemId: String): Pair<DraftState, Long>? {
        checkOpen()
        val item = index.items.firstOrNull { it.itemId == itemId } ?: return null
        return try {
            item.state to disk.readDraft(item).revision
        } catch (ignored: OutboxException.Corrupted) {
            null
        }
    }

    /**
     * Discards [itemId] only if it is still [DraftState.READY] at [revision], in one step (no edit can slip in
     * between the check and the discard). Returns whether it was discarded.
     */
    @Synchronized
    internal fun discardIfUnchanged(itemId: String, revision: Long): Boolean {
        if (version(itemId) != (DraftState.READY to revision)) return false
        discard(itemId)
        return true
    }

    /** The live key arrays (device secret key, draft keys), for tests that check [close] wipes them. */
    internal fun keyMaterial(): List<ByteArray> = listOf(index.secretKey) + index.items.map { it.key }

    private fun setState(itemId: String, state: DraftState) {
        val item = item(itemId)
        if (item.state == state) return
        writeIndex(index.withItems(index.items.map { if (it.itemId == itemId) it.withState(state) else it }))
    }

    /** Deletes the files of discarded drafts and removed images still on disk; what fails stays for a later try. */
    private fun deleteLeftovers() {
        for (image in leftoverImages.toList()) {
            try {
                disk.deleteAttachment(image.first, image.second)
                leftoverImages -= image
            } catch (ignored: IOException) {
                // Kept, tried again later; the draft no longer lists it and the next open deletes it (SPEC 5.3).
            }
        }
        for (itemId in leftovers.toList()) {
            try {
                disk.deleteDraftFiles(itemId)
                leftovers -= itemId
            } catch (ignored: IOException) {
                // Kept in leftovers, tried again later; the files hold no key and are unreadable (SPEC 5.3).
            } catch (ignored: UncheckedIOException) {
                // Listing the folder failed: same as above.
            }
        }
    }

    private fun writeIndex(newIndex: OutboxIndex) {
        disk.writeIndex(newIndex, dek)
        index = newIndex
    }

    private fun item(itemId: String): IndexItem {
        checkOpen()
        return index.items.firstOrNull { it.itemId == itemId } ?: throw OutboxException.NotFound()
    }

    private fun checkOpen() {
        if (closed) throw OutboxException.Closed()
    }

    /** The content with its tags normalized by the package rules, or InvalidDraft (SPEC 5.4: never unsendable). */
    private fun checked(itemId: String, content: DraftContent, createdAt: Long, updatedAt: Long): DraftContent {
        val item = OutboxItem(
            itemId = itemId, entryDate = content.entryDate, tzOffsetMin = content.tzOffsetMin, createdAt = createdAt,
            updatedAt = updatedAt, title = content.title, body = content.body, mood = content.mood,
            isFavorite = content.isFavorite, tags = content.tags,
        )
        val normalized = try {
            writer.checkItem(item)
        } catch (e: PackageException.InvalidItem) {
            throw OutboxException.InvalidDraft(e.message ?: "Invalid draft", e)
        } catch (e: PackageException.TooManyTags) {
            throw OutboxException.InvalidDraft("Too many tags", e)
        }
        // As it will read back: otherwise the same text would look changed (SPEC 5.2, "Bản khôi phục").
        return content.copy(
            title = content.title.wellFormed(),
            body = content.body.wellFormed(),
            tags = normalized.tags,
        )
    }

    private fun checkAttachment(draft: StoredDraft, data: ByteArray, mime: String, width: Int?, height: Int?) {
        val problem = when {
            draft.attachments.size >= MAX_ATTACHMENTS_PER_DRAFT -> OutboxException.TooManyAttachments()
            data.size > MAX_ATTACHMENT_BYTES -> OutboxException.TooLarge("attachment")
            mime !in IMAGE_MIMES -> OutboxException.InvalidAttachment("Image type")
            !isSide(width) || !isSide(height) -> OutboxException.InvalidAttachment("Image size")
            else -> null
        }
        if (problem != null) throw problem
    }

    private fun isSide(pixels: Int?) = pixels == null || pixels in 1..MAX_IMAGE_SIDE

    private fun sha256Hex(data: ByteArray): String =
        Sha256(options.sodium).hash(data).joinToString("") { "%02x".format(it) }

    private fun StoredDraft.changed(now: Long, newAttachments: List<DraftAttachment>) =
        StoredDraft(itemId, createdAt, now, revision + 1, content, newAttachments)

    companion object {
        const val DIR_NAME: String = "outbox"

        /** As many as one `.pdpkg` holds (SPEC 5.4). */
        const val MAX_DRAFTS: Int = 10_000

        /** SPEC 4.4. */
        const val MAX_ATTACHMENTS_PER_DRAFT: Int = 20

        /** SPEC 7.1 / 5.4: the package refuses larger images. */
        const val MAX_ATTACHMENT_BYTES: Int = 32 * 1024 * 1024

        /** SPEC 5.4: the package accepts 1 to 16384 pixels per side. */
        const val MAX_IMAGE_SIDE: Int = 16_384

        private const val KEY_BYTES = 32
        private val IMAGE_MIMES = setOf("image/jpeg", "image/webp")

        /** True when [dir] holds an outbox index. */
        fun indexExists(dir: Path): Boolean = Files.exists(dir.resolve(OutboxIndexCodec.FILE_NAME))

        /** True when [dir] holds any outbox file (index or encrypted draft). */
        fun hasData(dir: Path): Boolean = Files.isDirectory(dir) &&
            Files.list(dir).use { files -> files.anyMatch { it.fileName.toString().endsWith(".bin") } }

        /**
         * A new, empty outbox in [dir] with a new device identity (X25519 key pair, UUIDv7 id, [deviceName]),
         * replacing any index there; files of a previous outbox become orphans and are deleted. [dek] is borrowed.
         * Throws [OutboxException.InvalidDeviceName], `IOException`. Internal: only `DesktopVault` opens an
         * outbox, while it holds the instance lock of its data directory (SPEC 5.5).
         */
        internal fun initialize(
            dir: Path,
            dek: ByteArray,
            deviceName: String,
            options: OutboxOptions = OutboxOptions(),
        ): OutboxStore {
            val name = DeviceNames.normalize(deviceName) ?: throw OutboxException.InvalidDeviceName()
            Files.createDirectories(dir)
            val pair = SealedBox(options.sodium).generateKeyPair()
            val index = OutboxIndex(options.newId(), name, pair.publicKey, pair.secretKey, emptyList())
            var done = false
            try {
                OutboxDisk(dir, options).writeIndex(index, dek)
                done = true
            } finally {
                if (!done) pair.close()
            }
            return OutboxStore(dir, dek, index, options).cleanedUp(index)
        }

        /**
         * Opens the outbox in [dir] with [dek] (borrowed) and cleans what a crash left behind. Throws
         * [OutboxException.IndexMissing], [OutboxException.Corrupted] (also for a wrong DEK), NewerVersion,
         * `IOException`. Internal, as [initialize].
         */
        internal fun open(dir: Path, dek: ByteArray, options: OutboxOptions = OutboxOptions()): OutboxStore {
            val index = OutboxDisk(dir, options).readIndex(dek)
            return OutboxStore(dir, dek, index, options).cleanedUp(index)
        }

        /** Runs the clean-up; if it throws all the same, the store is closed (keys wiped) first (review 7e-D L5). */
        private fun OutboxStore.cleanedUp(index: OutboxIndex): OutboxStore {
            try {
                disk.cleanUp(index)
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: close only
                close()
                throw e
            }
            return this
        }
    }
}
