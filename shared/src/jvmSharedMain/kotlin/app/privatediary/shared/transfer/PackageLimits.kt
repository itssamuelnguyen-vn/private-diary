package app.privatediary.shared.transfer

import app.privatediary.shared.container.TagNames

/**
 * Zip bomb guards of a package (SPEC 5.4, the values of SPEC 7.1): counted on the bytes really read, never taken from
 * sizes declared in the file.
 */
data class PackageLimits(
    val maxHeaderBytes: Int = HEADER_BYTES,
    val maxAttachments: Int = ATTACHMENTS,
    val maxItems: Int = ITEMS,
    val maxTagsPerItem: Int = TAGS_PER_ITEM,
    val maxTags: Int = TAGS,
    val maxManifestBytes: Long = MANIFEST_BYTES,
    val maxItemsBytes: Long = ITEMS_BYTES,
    val maxItemLineBytes: Int = ITEM_LINE_BYTES,
    val maxAttachmentBytes: Int = ATTACHMENT_BYTES,
    val maxTotalBytes: Long = TOTAL_BYTES,
) {
    companion object {
        private const val KIB = 1024
        private const val MIB = 1024 * KIB
        private const val GIB = 1024L * MIB
        const val HEADER_BYTES = 64 * KIB
        /** Their list fits into [MANIFEST_BYTES] whatever their values are. */
        const val ATTACHMENTS = 100_000

        /** SPEC 5.4: the confirmation list of pass 1 is held in RAM, one line per item. */
        const val ITEMS = 10_000

        /** SPEC 5.4: tags of one item, counted once merged (phase 3f-1). */
        const val TAGS_PER_ITEM = 50

        /** SPEC 5.4: different tags of a package ([TagNames.key]); the phone holds them in RAM and in its table. */
        const val TAGS = 10_000
        /** Held in memory at once, so small (`maxAttachments` rows of about 300 bytes). */
        const val MANIFEST_BYTES = 32L * MIB
        const val ITEMS_BYTES = 2 * GIB
        const val ITEM_LINE_BYTES = 16 * MIB

        /** One attachment, counted while it is read. The writer refuses larger ones too. */
        const val ATTACHMENT_BYTES = 32 * MIB
        const val TOTAL_BYTES = 32 * GIB
        val DEFAULT = PackageLimits()
    }
}
