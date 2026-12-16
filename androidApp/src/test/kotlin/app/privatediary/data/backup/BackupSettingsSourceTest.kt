package app.privatediary.data.backup

import app.privatediary.domain.DisplayOutside
import app.privatediary.domain.FakeSecureSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** SPEC 7.1 (owner, 2026-12-16): a backup carries the six display settings and nothing else of this phone. */
class BackupSettingsSourceTest {
    private val secure = FakeSecureSettings()
    private var outside = mapOf<String, String>()
    private val source = BackupSettingsSource(
        secure,
        object : DisplayOutside {
            override suspend fun read() = outside

            override suspend fun apply(values: Map<String, String>) = error("a backup changes nothing")
        },
    )
    private val six = mapOf(
        "theme" to "dark",
        "language" to "en",
        "font_scale" to "1.15",
        "week_start" to "sunday",
        "mood_enabled" to "false",
        "on_this_day_enabled" to "false",
    )

    @Test
    fun `the six display settings are carried`() = runTest {
        secure.values += six - "theme" - "language"
        outside = mapOf("theme" to "dark", "language" to "en")
        assertEquals(six, source.read().values)
    }

    @Test
    fun `security settings, settings of this phone and keys are not`() = runTest {
        val never = listOf(
            "lock_timeout_sec", "wipe_after_failures", "biometric_enabled", "auto_backup_folder", "reminder_time",
            "kek_pass_copy", "kek_recovery_copy", "accessibility_trusted", "export_pending",
        )
        never.forEach { secure.values[it] = "1" }
        outside = never.associateWith { "1" } + ("theme" to "light")
        assertEquals(mapOf("theme" to "light"), source.read().values)
    }

    @Test
    fun `a setting never chosen, or with a value that is not one of its own, is left out`() = runTest {
        secure.values["week_start"] = "friday"
        secure.values["mood_enabled"] = "true"
        outside = mapOf("language" to "fr")
        assertEquals(mapOf("mood_enabled" to "true"), source.read().values)
    }
}
