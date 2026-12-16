package app.privatediary.data.backup

import app.privatediary.domain.DisplayOutside
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.shared.backup.BackupSettingKeys
import app.privatediary.shared.model.BackupSettings

/**
 * The six display settings a backup carries (SPEC 7.1): theme, language, text size, first day of the week, moods and
 * "on this day". Read by name, one by one: security settings (auto-lock time, deleting after 20 wrong passwords),
 * settings of this phone (fingerprint, the automatic backup's folder, the reminder) and keys are never even looked at.
 * One that was never chosen is left out.
 */
class BackupSettingsSource(private val secure: SecureSettingsStore, private val outside: DisplayOutside) {
    suspend fun read(): BackupSettings {
        val inside = BackupSettingKeys.IN_DATABASE.mapNotNull { key -> secure.get(key)?.let { key to it } }
        val all = inside + outside.read().filterKeys { it in BackupSettingKeys.OUTSIDE_DATABASE }.toList()
        return BackupSettings(all.filter { (key, value) -> BackupSettingKeys.isAllowed(key, value) }.toMap())
    }
}
