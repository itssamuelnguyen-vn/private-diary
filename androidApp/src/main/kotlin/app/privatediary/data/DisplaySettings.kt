package app.privatediary.data

import android.database.SQLException
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.security.SessionLockedException
import app.privatediary.shared.backup.BackupSettingKeys
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Display and writing settings (SPEC 4.15) that apply once the app is unlocked. */
data class DisplaySettings(
    /** Times the phone's own font size. */
    val fontScale: Float = 1f,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
    val moodEnabled: Boolean = true,
    val onThisDayEnabled: Boolean = true,
) {
    companion object {
        /** The sizes to choose from. */
        val FONT_SCALES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f)

        val WEEK_STARTS = listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    }
}

/**
 * [DisplaySettings] in `settings_secure`, under the names and values a backup carries ([BackupSettingKeys], SPEC 7.1).
 * Read after an unlock ([load]) and back to the defaults on a lock ([clear]): nothing of them is known outside the
 * encrypted database.
 */
class DisplaySettingsStore(private val secure: SecureSettingsStore) {
    private val mutable = MutableStateFlow(DisplaySettings())
    val current: StateFlow<DisplaySettings> = mutable.asStateFlow()

    /** A value that cannot be read, or that this version does not know, is the default. */
    suspend fun load() {
        mutable.value = try {
            val default = DisplaySettings()
            DisplaySettings(
                read(BackupSettingKeys.FONT_SCALE)?.toFloat() ?: default.fontScale,
                read(BackupSettingKeys.WEEK_START)?.let { DayOfWeek.valueOf(it.uppercase()) } ?: default.weekStart,
                read(BackupSettingKeys.MOOD_ENABLED)?.toBoolean() ?: default.moodEnabled,
                read(BackupSettingKeys.ON_THIS_DAY_ENABLED)?.toBoolean() ?: default.onThisDayEnabled,
            )
        } catch (expected: SessionLockedException) {
            DisplaySettings()
        } catch (expected: SQLException) {
            DisplaySettings()
        }
    }

    fun clear() {
        mutable.value = DisplaySettings()
    }

    suspend fun setFontScale(scale: Float) = save(BackupSettingKeys.FONT_SCALE, scale.toString()) {
        it.copy(fontScale = scale)
    }

    suspend fun setWeekStart(day: DayOfWeek) = save(BackupSettingKeys.WEEK_START, day.name.lowercase()) {
        it.copy(weekStart = day)
    }

    suspend fun setMoodEnabled(on: Boolean) = save(BackupSettingKeys.MOOD_ENABLED, on.toString()) {
        it.copy(moodEnabled = on)
    }

    suspend fun setOnThisDayEnabled(on: Boolean) = save(BackupSettingKeys.ON_THIS_DAY_ENABLED, on.toString()) {
        it.copy(onThisDayEnabled = on)
    }

    private suspend fun read(key: String): String? = secure.get(key)?.takeIf { BackupSettingKeys.isAllowed(key, it) }

    /** Applied only once it is stored. */
    private suspend fun save(key: String, value: String, change: (DisplaySettings) -> DisplaySettings) {
        check(BackupSettingKeys.isAllowed(key, value)) { "not a value of this setting" }
        secure.put(key, value)
        mutable.value = change(mutable.value)
    }
}
