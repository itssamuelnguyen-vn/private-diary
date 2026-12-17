package app.privatediary.shared.backup

/** Zip bomb guards (SPEC 7.1, 7.2): counted on the bytes really read, never taken from sizes declared in the file. */
data class BackupLimits(
    val maxHeaderBytes: Int = HEADER_BYTES,
    val maxAttachments: Int = ATTACHMENTS,
    val maxEntries: Int = ENTRIES,
    val maxTags: Int = TAGS,
    val maxTemplates: Int = TEMPLATES,
    val maxManifestBytes: Long = MANIFEST_BYTES,
    val maxSmallFileBytes: Long = SMALL_FILE_BYTES,
    val maxSettingsBytes: Long = SETTINGS_BYTES,
    val maxEntriesBytes: Long = ENTRIES_BYTES,
    val maxEntryLineBytes: Int = ENTRY_LINE_BYTES,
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
        const val ENTRIES = 1_000_000
        const val TAGS = 100_000
        const val TEMPLATES = 10_000

        /** Held in memory at once, so small (`maxAttachments` rows of about 300 bytes). */
        const val MANIFEST_BYTES = 32L * MIB
        const val SMALL_FILE_BYTES = 16L * MIB
        const val SETTINGS_BYTES = 1L * MIB
        const val ENTRIES_BYTES = 2 * GIB
        const val ENTRY_LINE_BYTES = 16 * MIB

        /** SPEC 7.1: one attachment, counted while it is read. */
        const val ATTACHMENT_BYTES = 32 * MIB
        const val TOTAL_BYTES = 32 * GIB
        val DEFAULT = BackupLimits()
    }
}
