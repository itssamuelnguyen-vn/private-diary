package app.privatediary.shared.backup

import app.privatediary.shared.container.ArchivePaths
import app.privatediary.shared.container.ContentRules
import app.privatediary.shared.container.TagNames
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate

/**
 * What a backup may hold (SPEC 7.1, schema of SPEC 3.2), checked by the reader and by the writer alike: "Check
 * backup" (SPEC 7.4) never passes a file the restore would refuse, and the phone never writes one.
 *
 * Only what the phone itself guarantees is required, so a backup of real data is never refused: tag names must be
 * non-blank, unique by [TagNames.key] (the phone's own comparison) and at most 256 characters as written. The rules
 * of a `.pdpkg` (SPEC 5.4) are tighter: 64 characters, which the phone asks for when a tag is typed but did not
 * always, and no invisible character, which it does not check.
 */
internal object BackupRules {
    /** SPEC 3.2 `entries.origin`. */
    private val ORIGINS = setOf("android", "desktop", "import")

    fun checkManifest(m: BackupManifest, limits: BackupLimits) {
        ensure(m.format == BackupManifest.FORMAT) { BackupException.BadArchive("Unknown manifest format") }
        ensure(m.counts.entries >= 0 && m.counts.tags >= 0 && m.counts.templates >= 0) {
            BackupException.ManifestMismatch("Counts")
        }
        ensure(m.counts.entries <= limits.maxEntries) { BackupException.TooLarge("entry count") }
        ensure(m.counts.tags <= limits.maxTags) { BackupException.TooLarge("tags") }
        ensure(m.counts.templates <= limits.maxTemplates) { BackupException.TooLarge("templates") }
        ensure(m.attachments.size <= limits.maxAttachments) { BackupException.TooLarge("attachments") }
        ensure(m.attachments.size == m.counts.attachments) { BackupException.ManifestMismatch("Attachment count") }
        ensure(m.attachments.map { it.id }.toSet().size == m.attachments.size) {
            BackupException.ManifestMismatch("Duplicate attachment id")
        }
        for (info in m.attachments) checkAttachment(info, limits)
        // Each is at most maxAttachmentBytes here, so the sum cannot overflow.
        ensure(m.attachments.sumOf { it.size } <= limits.maxTotalBytes) { BackupException.TooLarge("declared total") }
    }

    private fun checkAttachment(info: BackupAttachmentInfo, limits: BackupLimits) {
        ensure(isId(info.id) && isId(info.entryId)) { BackupException.ManifestMismatch("Attachment ids") }
        ensure(ContentRules.isImageType(info.kind, info.mime)) { BackupException.ManifestMismatch("Attachment type") }
        ensure(info.size >= 0 && ContentRules.isSha256(info.sha256)) {
            BackupException.ManifestMismatch("Attachment size or hash")
        }
        ensure(ContentRules.isAttachmentLayout(info.width, info.height, info.position, info.createdAt)) {
            BackupException.ManifestMismatch("Attachment dimensions, position or time")
        }
        ensure(info.size <= limits.maxAttachmentBytes) { BackupException.TooLarge("declared attachment") }
    }

    fun checkEntryValues(e: BackupEntry) {
        ensure(isId(e.id)) { BackupException.InvalidContent("Entry id") }
        ensure(ContentRules.isRealDate(e.entryDate)) { BackupException.InvalidContent("Entry date") }
        ensure(ContentRules.isMood(e.mood)) { BackupException.InvalidContent("Mood") }
        ensure(e.origin in ORIGINS) { BackupException.InvalidContent("Origin") }
        ensure(ContentRules.isTzOffset(e.tzOffsetMin)) { BackupException.InvalidContent("Time zone offset") }
        ensure(ContentRules.isTimestamp(e.createdAt) && ContentRules.isTimestamp(e.updatedAt)) {
            BackupException.InvalidContent("Timestamps")
        }
    }

    fun isId(text: String): Boolean = ArchivePaths.UUID.matches(text)
}

/**
 * The content of one backup against its manifest, in archive order (SPEC 7.1): unique ids for tags, templates and
 * entries; unique tag names; every tag id of an entry is a tag of the backup; every attachment id of an entry is in
 * the manifest, under that entry, referred to once; and at [finish], no attachment is left without its entry.
 */
internal class BackupContentCheck(manifest: BackupManifest) {
    val expected: Map<String, BackupAttachmentInfo> = manifest.attachments.associateBy { it.id }
    private val tagIds = HashSet<String>()
    private val tagKeys = HashSet<String>()
    private val templateIds = HashSet<String>()
    private val entryIds = HashSet<String>()
    private val referenced = HashSet<String>()

    fun tag(tag: BackupTag) {
        ensure(BackupRules.isId(tag.id)) { BackupException.InvalidContent("Tag id") }
        ensure(tagIds.add(tag.id)) { BackupException.InvalidContent("Duplicate tag id") }
        ensure(tag.name.isNotBlank()) { BackupException.InvalidContent("Empty tag") }
        ensure(!TagNames.tooLongToCompare(tag.name)) { BackupException.InvalidContent("Tag too long") }
        ensure(tagKeys.add(TagNames.key(tag.name))) { BackupException.InvalidContent("Duplicate tag name") }
    }

    fun template(template: BackupTemplate) {
        ensure(BackupRules.isId(template.id)) { BackupException.InvalidContent("Template id") }
        ensure(templateIds.add(template.id)) { BackupException.InvalidContent("Duplicate template id") }
    }

    fun entry(entry: BackupEntry) {
        BackupRules.checkEntryValues(entry)
        ensure(entryIds.add(entry.id)) { BackupException.InvalidContent("Duplicate entry id") }
        ensure(entry.tagIds.size <= BackupEntry.MAX_LIST) { BackupException.TooLarge(BackupEntry.TAGS) }
        ensure(entry.attachmentIds.size <= BackupEntry.MAX_LIST) { BackupException.TooLarge(BackupEntry.IMAGES) }
        ensure(entry.tagIds.all { it in tagIds }) { BackupException.InvalidContent("Unknown tag") }
        ensure(entry.tagIds.toSet().size == entry.tagIds.size) { BackupException.InvalidContent("Tag listed twice") }
        for (id in entry.attachmentIds) {
            val info = expected[id] ?: throw BackupException.ManifestMismatch("Attachment not in the manifest")
            ensure(info.entryId == entry.id) { BackupException.ManifestMismatch("Attachment of another entry") }
            ensure(referenced.add(id)) { BackupException.ManifestMismatch("Attachment referred to twice") }
        }
    }

    fun finish() {
        ensure(referenced == expected.keys) { BackupException.ManifestMismatch("Attachment of no entry") }
    }
}
