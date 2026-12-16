package app.privatediary.data

import android.database.SQLException
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupSettingKeys
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

/** SPEC 3.5, 4.15: stored only in settings_secure, with the names and values of a backup; defaults while locked. */
class DisplaySettingsTest {
    private val secure = FakeSecureSettings()
    private val store = DisplaySettingsStore(secure)

    @Test
    fun `every choice is stored as a backup writes it and read again`() = runBlocking {
        store.setWeekStart(DayOfWeek.SUNDAY)
        store.setMoodEnabled(false)
        store.setOnThisDayEnabled(false)
        for (scale in DisplaySettings.FONT_SCALES) store.setFontScale(scale)
        assertEquals(
            mapOf("font_scale" to "1.5", "week_start" to "sunday", "mood_enabled" to "false",
                "on_this_day_enabled" to "false"),
            secure.values.toMap(),
        )
        secure.values.forEach { (key, value) -> assertEquals(true, BackupSettingKeys.isAllowed(key, value), key) }
        val again = DisplaySettingsStore(secure).apply { load() }
        assertEquals(DisplaySettings(1.5f, DayOfWeek.SUNDAY, false, false), again.current.value)
    }

    @Test
    fun `a value this version does not know is the default`() = runBlocking {
        secure.values += mapOf("font_scale" to "9.9", "week_start" to "friday", "mood_enabled" to "maybe")
        store.load()
        assertEquals(DisplaySettings(), store.current.value)
    }

    @Test
    fun `a lock forgets them, and a load while locked gives the defaults`() = runBlocking {
        val session = SessionManager()
        val locked = DisplaySettingsStore(FakeSecureSettings(session).apply { values["mood_enabled"] = "false" })
        locked.load()
        assertEquals(DisplaySettings(), locked.current.value)
        store.setMoodEnabled(false)
        store.clear()
        assertEquals(DisplaySettings(), store.current.value)
    }

    @Test
    fun `a choice that could not be stored is not applied`() {
        secure.beforePut = { throw SQLException("test") }
        assertFailsWith<SQLException> { runBlocking { store.setMoodEnabled(false) } }
        assertEquals(DisplaySettings(), store.current.value)
    }
}
