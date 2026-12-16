package app.privatediary.data.backup

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import app.privatediary.domain.DisplayOutside
import app.privatediary.shared.backup.BackupSettingKeys
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import kotlinx.coroutines.flow.first

/**
 * The theme (DataStore `ui_settings`) and the app's own language (kept by Android, API 33 and later; older phones
 * follow the system and carry none), for a backup and a restore (SPEC 3.5, 7.1, 7.5).
 */
class AndroidDisplayOutside(private val context: Context, private val themes: ThemePreferenceStore) : DisplayOutside {
    override suspend fun read(): Map<String, String> = buildMap {
        themes.chosen.first()?.let { put(BackupSettingKeys.THEME, it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val own = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (!own.isEmpty) put(BackupSettingKeys.LANGUAGE, own[0].language)
        }
    }

    override suspend fun apply(values: Map<String, String>) {
        values[BackupSettingKeys.THEME]?.let { themes.set(ThemeMode.fromKey(it)) }
        val language = values[BackupSettingKeys.LANGUAGE]
        if (language != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)
            locales.applicationLocales = LocaleList.forLanguageTags(language)
        }
    }
}
