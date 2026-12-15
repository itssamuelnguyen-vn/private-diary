package app.privatediary.ui.theme

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

/** SPEC 3.5, 4.15: the stored theme choice; anything unknown means "follow the system". */
class ThemeModeTest {
    @Test
    fun `known keys map to their mode and anything else to system`() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("system"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("purple"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
    }

    @Test
    fun `the store starts at system and keeps the last choice`() = runTest {
        val dir = Files.createTempDirectory("theme").toFile()
        val store = ThemePreferenceStore(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { dir.resolve("ui.preferences_pb") },
        )
        assertEquals(ThemeMode.SYSTEM, store.mode.first())
        store.set(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, store.mode.first())
        dir.deleteRecursively()
    }
}
