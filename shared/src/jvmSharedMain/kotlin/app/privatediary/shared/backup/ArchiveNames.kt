package app.privatediary.shared.backup

import app.privatediary.shared.container.ArchivePaths

/** The fixed names of a backup archive (SPEC 7.1). */
internal object ArchiveNames {
    const val MANIFEST = "manifest.json"
    const val TAGS = "tags.json"
    const val TEMPLATES = "templates.json"
    const val SETTINGS = "settings.json"
    const val ENTRIES = "entries.jsonl"
    const val ATTACHMENTS_DIR = "attachments/"

    val REQUIRED = listOf(MANIFEST, TAGS, TEMPLATES, SETTINGS, ENTRIES)

    /** Lower-case 8-4-4-4-12 hex: the ids of the app (UUIDv7, SPEC 3.1). */
    val UUID = ArchivePaths.UUID

    fun attachment(id: String) = ATTACHMENTS_DIR + id

    /**
     * The attachment id of [name], null for one of [REQUIRED]; anything else (an unsafe path, an unknown name, an
     * id that is not a UUID) is refused.
     */
    fun classify(name: String): String? {
        ArchivePaths.requireSafe(name, BackupErrors)
        if (name in REQUIRED) return null
        val id = name.removePrefix(ATTACHMENTS_DIR)
        if (id != name && UUID.matches(id)) return id
        throw BackupException.BadArchive("Unexpected file in the archive")
    }
}
