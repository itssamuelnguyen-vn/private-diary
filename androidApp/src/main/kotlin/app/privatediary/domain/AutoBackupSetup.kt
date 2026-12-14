package app.privatediary.domain

/**
 * Turning the automatic backup on and off (SPEC 7.3, phase 4b-4) and the "last backup" of the settings page.
 *
 * Turning it on needs the app password typed again (a [Reauthenticated] proof, counted, SPEC 4.2): like a manual
 * backup (review 4b-2 #6), it makes files wrapped with KEK_pass, so a holder of the unlocked phone must not be able
 * to point it at a folder of theirs. The folder's persistable permission is kept while it is on and given back when
 * it is turned off; the backups already made stay where they are.
 */
class AutoBackupSetup(
    private val settings: SecureSettingsStore,
    private val folder: BackupFolder,
    private val now: () -> Long,
) {
    /** What the backup screen shows. [error]: the time and reason of the last failed run, if any. */
    data class Status(
        val config: AutoBackupConfig?,
        val folderName: String?,
        val lastAuto: Long?,
        val error: Pair<Long, AutoBackupError>?,
    )

    suspend fun status(): Status {
        val config = AutoBackupConfig.decode(settings.get(BackupKeys.AUTO_CONFIG))
        return Status(
            config = config,
            folderName = config?.let { runCatchingName(it.treeUri) },
            lastAuto = settings.get(BackupKeys.AUTO_LAST)?.toLongOrNull(),
            error = AutoBackupError.parse(settings.get(BackupKeys.AUTO_ERROR)),
        )
    }

    /** Turns it on for [treeUri]; [proof] (the app password, just typed) is spent here. */
    suspend fun enable(treeUri: String, period: AutoBackupPeriod, keep: Int, proof: Reauthenticated?) {
        require(proof != null && proof.consume()) { "Turning on the automatic backup needs the app password" }
        val previous = AutoBackupConfig.decode(settings.get(BackupKeys.AUTO_CONFIG))?.treeUri
        folder.keep(treeUri)
        try {
            forgetOtherFolders(treeUri)
            settings.put(BackupKeys.AUTO_CONFIG, AutoBackupConfig(treeUri, period, keep).encode())
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: give the permission back only
            // Not turned on: a permission kept for nothing would never be given back (review 4b-3/4b-4 #13d).
            if (previous != treeUri) folder.release(treeUri)
            throw e
        }
        settings.remove(BackupKeys.AUTO_ERROR)
        if (previous != null && previous != treeUri) folder.release(previous) // the folder it replaced
    }

    /**
     * Rotation deletes only listed documents: those of another folder (turned off, then on for a new one) could never
     * be deleted again and would stop it (review 4b-3/4b-4 #3). They stay where they are, no longer listed.
     */
    private suspend fun forgetOtherFolders(treeUri: String) {
        val docs = settings.get(BackupKeys.AUTO_DOCS)?.split("\n")?.filter { it.isNotEmpty() } ?: return
        val here = docs.filter { folder.contains(treeUri, it) }
        when {
            here.size == docs.size -> Unit
            here.isEmpty() -> settings.remove(BackupKeys.AUTO_DOCS)
            else -> settings.put(BackupKeys.AUTO_DOCS, here.joinToString("\n"))
        }
    }

    /** A new period or number to keep; nothing else changes. No-op when it is off. */
    suspend fun change(period: AutoBackupPeriod, keep: Int) {
        val config = AutoBackupConfig.decode(settings.get(BackupKeys.AUTO_CONFIG)) ?: return
        settings.put(BackupKeys.AUTO_CONFIG, config.copy(period = period, keep = keep).encode())
    }

    suspend fun disable() {
        val config = AutoBackupConfig.decode(settings.get(BackupKeys.AUTO_CONFIG))
        settings.remove(BackupKeys.AUTO_CONFIG)
        settings.remove(BackupKeys.AUTO_ERROR)
        config?.let { folder.release(it.treeUri) }
    }

    /** The last backup of any kind (manual or automatic), or null when there was none. */
    suspend fun lastBackup(): Long? = settings.get(BackupKeys.LAST_BACKUP)?.toLongOrNull()

    /** SPEC 7.3: remind when there was no backup, or none in the last 14 days. */
    suspend fun reminderDue(): Boolean = lastBackup()?.let { now() - it > REMINDER_MS } ?: true

    private fun runCatchingName(treeUri: String): String? = try {
        folder.folderName(treeUri)
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary with the provider: the name is only for the user's information.
        null
    }

    companion object {
        const val REMINDER_MS = 14L * 24 * 60 * 60 * 1000
    }
}
