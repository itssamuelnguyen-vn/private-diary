package app.privatediary.shared.transfer

import app.privatediary.shared.container.ArchivePaths
import app.privatediary.shared.container.ensureThat
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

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
    /** SPEC 3.2 / 4.4: images are re-encoded to one of these before they are stored. */
    private val MIMES = setOf("image/jpeg", "image/webp")
    private const val KIND = "image"
    private const val MAX_TAG_CHARS = 64
    private val MOODS = 1..5
    private val DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    fun checkManifest(m: PackageManifest, limits: PackageLimits) {
        ensureThat(m.format == PackageManifest.FORMAT) { PackageException.BadArchive("Unknown manifest format") }
        ensureThat(m.deviceId.isNotBlank() && m.deviceId.none { it.isISOControl() }) {
            PackageException.ManifestMismatch("Device id")
        }
        ensureThat(m.counts.items >= 0) { PackageException.ManifestMismatch("Item count") }
        ensureThat(m.attachments.size <= limits.maxAttachments) { PackageException.TooLarge("attachments") }
        ensureThat(m.attachments.size == m.counts.attachments) {
            PackageException.ManifestMismatch("Attachment count")
        }
        ensureThat(m.attachments.map { it.id }.toSet().size == m.attachments.size) {
            PackageException.ManifestMismatch("Duplicate attachment id")
        }
        for (info in m.attachments) checkAttachment(info, limits)
    }

    private fun checkAttachment(info: PackageAttachmentInfo, limits: PackageLimits) {
        ensureThat(ArchivePaths.UUID.matches(info.id) && ArchivePaths.UUID.matches(info.itemId)) {
            PackageException.ManifestMismatch("Attachment ids")
        }
        ensureThat(info.kind == KIND && info.mime in MIMES) { PackageException.ManifestMismatch("Attachment type") }
        ensureThat(info.size >= 0 && SHA256.matches(info.sha256)) {
            PackageException.ManifestMismatch("Attachment size or hash")
        }
        ensureThat(info.size <= limits.maxAttachmentBytes) { PackageException.TooLarge("declared attachment") }
    }

    /**
     * Checks [item] and returns it with its tags normalized: trimmed, refused when empty, longer than 64 characters
     * (counted after NFC) or holding a control character, and merged when equal ignoring case (and Unicode form); the
     * first spelling stays, byte for byte.
     */
    fun normalizeItem(item: OutboxItem): OutboxItem {
        ensureThat(ArchivePaths.UUID.matches(item.itemId)) { PackageException.InvalidItem("Item id") }
        ensureThat(isRealDate(item.entryDate)) { PackageException.InvalidItem("Entry date") }
        ensureThat(item.mood == null || item.mood in MOODS) { PackageException.InvalidItem("Mood") }
        return item.copy(tags = normalizeTags(item.tags))
    }

    private fun isRealDate(text: String): Boolean = DATE.matches(text) && try {
        LocalDate.parse(text) // ISO_LOCAL_DATE is strict: 2026-02-31 is refused
        true
    } catch (expected: DateTimeParseException) {
        false
    }

    private fun normalizeTags(tags: List<String>): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>(tags.size)
        for (raw in tags) {
            val name = raw.trim()
            ensureThat(name.isNotEmpty()) { PackageException.InvalidItem("Empty tag") }
            ensureThat(name.codePoints().noneMatch { Character.getType(it) == Character.CONTROL.toInt() }) {
                PackageException.InvalidItem("Control character in a tag")
            }
            val nfc = Normalizer.normalize(name, Normalizer.Form.NFC)
            ensureThat(nfc.codePointCount(0, nfc.length) <= MAX_TAG_CHARS) {
                PackageException.InvalidItem("Tag too long")
            }
            if (seen.add(nfc.lowercase(Locale.ROOT))) out += name
        }
        return out
    }
}

/**
 * Items against the manifest: unique item ids; every attachment id of an item is in the manifest, under that item,
 * referred to once; and at [finish], no attachment of the manifest is left without its item.
 */
internal class PackageContentCheck(manifest: PackageManifest) {
    val expected: Map<String, PackageAttachmentInfo> = manifest.attachments.associateBy { it.id }
    private val itemIds = HashSet<String>()
    private val referenced = HashSet<String>()

    /** The normalized item. */
    fun item(item: OutboxItem): OutboxItem {
        val normalized = PackageRules.normalizeItem(item)
        ensureThat(itemIds.add(item.itemId)) { PackageException.InvalidItem("Duplicate item id") }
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
