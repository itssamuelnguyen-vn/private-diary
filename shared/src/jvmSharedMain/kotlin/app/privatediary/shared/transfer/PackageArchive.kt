package app.privatediary.shared.transfer

import app.privatediary.shared.container.ArchivePaths
import app.privatediary.shared.container.ContentRules
import app.privatediary.shared.container.TagNames
import app.privatediary.shared.container.ensureThat
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest

/** The fixed names of a package archive (SPEC 5.4). */
internal object PackageArchiveNames {
    const val MANIFEST = "manifest.json"
    const val ITEMS = "items.jsonl"
    private const val ATTACHMENTS_DIR = "attachments/"

    val REQUIRED = listOf(MANIFEST, ITEMS)

    fun attachment(id: String) = ATTACHMENTS_DIR + id

    /**
     * The attachment id of [name], null for one of [REQUIRED]; anything else (an unsafe path, an unknown name, an
     * id that is not a UUID) is refused.
     */
    fun classify(name: String): String? {
        ArchivePaths.requireSafe(name, PackageErrors)
        if (name in REQUIRED) return null
        val id = name.removePrefix(ATTACHMENTS_DIR)
        if (id != name && ArchivePaths.UUID.matches(id)) return id
        throw PackageException.BadArchive("Unexpected file in the archive")
    }
}

/**
 * What a package may hold (SPEC 5.4), checked by the reader and by the writer alike, so the desktop never makes a
 * package the phone refuses.
 */
internal object PackageRules {
    fun checkManifest(m: PackageManifest, limits: PackageLimits) {
        ensureThat(m.format == PackageManifest.FORMAT) { PackageException.BadArchive("Unknown manifest format") }
        ensureThat(m.deviceId.isNotBlank() && m.deviceId.none { it.isISOControl() }) {
            PackageException.ManifestMismatch("Device id")
        }
        ensureThat(m.counts.items >= 0) { PackageException.ManifestMismatch("Item count") }
        ensureThat(m.counts.items <= limits.maxItems) { PackageException.TooLarge("item count") }
        ensureThat(m.attachments.size <= limits.maxAttachments) { PackageException.TooLarge("attachments") }
        ensureThat(m.attachments.size == m.counts.attachments) {
            PackageException.ManifestMismatch("Attachment count")
        }
        ensureThat(m.attachments.map { it.id }.toSet().size == m.attachments.size) {
            PackageException.ManifestMismatch("Duplicate attachment id")
        }
        for (info in m.attachments) checkAttachment(info, limits)
        // Each is at most maxAttachmentBytes here, so the sum cannot overflow.
        ensureThat(m.attachments.sumOf { it.size } <= limits.maxTotalBytes) {
            PackageException.TooLarge("declared total")
        }
    }

    private fun checkAttachment(info: PackageAttachmentInfo, limits: PackageLimits) {
        ensureThat(ArchivePaths.UUID.matches(info.id) && ArchivePaths.UUID.matches(info.itemId)) {
            PackageException.ManifestMismatch("Attachment ids")
        }
        ensureThat(ContentRules.isImageType(info.kind, info.mime)) {
            PackageException.ManifestMismatch("Attachment type")
        }
        ensureThat(info.size >= 0 && ContentRules.isSha256(info.sha256)) {
            PackageException.ManifestMismatch("Attachment size or hash")
        }
        ensureThat(ContentRules.isAttachmentLayout(info.width, info.height, info.position, info.createdAt)) {
            PackageException.ManifestMismatch("Attachment dimensions, position or time")
        }
        ensureThat(info.size <= limits.maxAttachmentBytes) { PackageException.TooLarge("declared attachment") }
    }

    /**
     * Checks [item] and returns it with its tags normalized: trimmed, refused when empty, longer than 64 characters
     * (counted after NFC) or holding an invisible character ([TagNames]), and merged when their [TagNames.key] is
     * equal (case and Unicode form ignored); the first spelling stays, byte for byte. More than
     * [PackageLimits.maxTagsPerItem] of them once merged: [PackageException.TooManyTags]. More than
     * [OutboxItem.MAX_RAW_LIST] tags as written, or images: see [tooMany].
     */
    fun normalizeItem(item: OutboxItem, limits: PackageLimits): OutboxItem {
        ensureThat(item.tags.size <= OutboxItem.MAX_RAW_LIST) { tooMany(OutboxItem.TAGS) }
        ensureThat(item.attachmentIds.size <= OutboxItem.MAX_RAW_LIST) { tooMany(OutboxItem.ATTACHMENTS) }
        ensureThat(ArchivePaths.UUID.matches(item.itemId)) { PackageException.InvalidItem("Item id") }
        ensureThat(ContentRules.isRealDate(item.entryDate)) { PackageException.InvalidItem("Entry date") }
        ensureThat(ContentRules.isMood(item.mood)) { PackageException.InvalidItem("Mood") }
        ensureThat(ContentRules.isTzOffset(item.tzOffsetMin)) { PackageException.InvalidItem("Time zone offset") }
        ensureThat(ContentRules.isTimestamp(item.createdAt) && ContentRules.isTimestamp(item.updatedAt)) {
            PackageException.InvalidItem("Timestamps")
        }
        return item.copy(tags = normalizeTags(item.tags, limits.maxTagsPerItem))
    }

    /** More than [OutboxItem.MAX_RAW_LIST] of [what] in one item, whether the reader or the writer finds it. */
    fun tooMany(what: String): PackageException =
        when (what) {
            OutboxItem.TAGS -> PackageException.TooManyTags(inOneItem = true)
            else -> PackageException.TooLarge(ITEM_IMAGES)
        }

    private const val ITEM_IMAGES = "images of one item"

    private fun normalizeTags(tags: List<String>, max: Int): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (raw in tags) {
            val name = raw.trim()
            TagNames.problem(name)?.let { throw PackageException.InvalidItem(it) }
            if (!seen.add(TagNames.key(name))) continue
            // At the first one too many: nothing grows with the length of a hostile list.
            ensureThat(out.size < max) { PackageException.TooManyTags(inOneItem = true) }
            out += name
        }
        return out
    }
}

/**
 * Items against the manifest: unique item ids; every attachment id of an item is in the manifest, under that item,
 * referred to once; and at [finish], no attachment of the manifest is left without its item. Counts the different tags
 * of the package as the items go by.
 */
internal class PackageContentCheck(manifest: PackageManifest, private val limits: PackageLimits) {
    val expected: Map<String, PackageAttachmentInfo> = manifest.attachments.associateBy { it.id }
    private val itemIds = HashSet<String>()
    private val tagKeys = HashSet<String>()
    private val referenced = HashSet<String>()

    /** The normalized item. */
    fun item(item: OutboxItem): OutboxItem {
        val normalized = PackageRules.normalizeItem(item, limits)
        ensureThat(itemIds.add(item.itemId)) { PackageException.InvalidItem("Duplicate item id") }
        normalized.tags.mapTo(tagKeys, TagNames::key)
        ensureThat(tagKeys.size <= limits.maxTags) { PackageException.TooManyTags(inOneItem = false) }
        for (id in item.attachmentIds) {
            val info = expected[id] ?: throw PackageException.ManifestMismatch("Attachment not in the manifest")
            ensureThat(info.itemId == item.itemId) { PackageException.ManifestMismatch("Attachment of another item") }
            ensureThat(referenced.add(id)) { PackageException.ManifestMismatch("Attachment referred to twice") }
        }
        return normalized
    }

    fun finish() {
        ensureThat(referenced == expected.keys) { PackageException.ManifestMismatch("Attachment of no item") }
    }
}
