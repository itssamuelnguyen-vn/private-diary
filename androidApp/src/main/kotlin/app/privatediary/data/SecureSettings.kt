package app.privatediary.data

import app.privatediary.data.db.SecureSettingEntity
import app.privatediary.domain.SecureSettingsStore

/** `settings_secure` (SPEC 3.2, 7.3), inside the encrypted database: readable only while the app is unlocked. */
class SecureSettings(private val holder: DatabaseHolder) : SecureSettingsStore {
    override suspend fun get(key: String): String? = holder.withDb { it.secureSettingDao().get(key) }

    override suspend fun put(key: String, value: String) {
        holder.withDb { it.secureSettingDao().put(SecureSettingEntity(key, value)) }
    }

    override suspend fun remove(key: String) {
        holder.withDb { it.secureSettingDao().remove(key) }
    }
}
