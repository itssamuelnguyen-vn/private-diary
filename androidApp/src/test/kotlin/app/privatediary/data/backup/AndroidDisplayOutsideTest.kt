package app.privatediary.data.backup

import android.app.Application
import android.app.LocaleManager
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.MemoryDataStore
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 3.5, 7.5: the theme and the language of the app, read for a backup and set by a restore. */
@RunWith(AndroidJUnit4::class)
class AndroidDisplayOutsideTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val themes = ThemePreferenceStore(MemoryDataStore())
    private val locales = app.getSystemService(LocaleManager::class.java)
    private val outside = AndroidDisplayOutside(app, themes)

    @Test
    fun whatWasReadCanBeSetAgain() = runBlocking {
        themes.set(ThemeMode.DARK)
        locales.applicationLocales = LocaleList.forLanguageTags("en")
        val read = outside.read()
        assertEquals(mapOf("theme" to "dark", "language" to "en"), read)
        themes.set(ThemeMode.LIGHT)
        locales.applicationLocales = LocaleList.forLanguageTags("vi")
        outside.apply(read)
        assertEquals(read, outside.read())
    }

    @Test
    fun whatWasNeverChosenIsNotCarried() = runBlocking {
        locales.applicationLocales = LocaleList.getEmptyLocaleList()
        assertEquals(emptyMap(), outside.read())
        themes.set(ThemeMode.SYSTEM)
        assertEquals(mapOf("theme" to "system"), outside.read())
    }

    @Test
    fun whatABackupDoesNotCarryStaysAsItIs() = runBlocking {
        themes.set(ThemeMode.DARK)
        locales.applicationLocales = LocaleList.forLanguageTags("en")
        outside.apply(emptyMap())
        assertEquals(ThemeMode.DARK, themes.mode.first())
        assertEquals("en", locales.applicationLocales.toLanguageTags())
    }
}
