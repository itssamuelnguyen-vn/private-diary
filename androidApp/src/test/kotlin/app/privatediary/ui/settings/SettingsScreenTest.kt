package app.privatediary.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.FakeCrypto
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.15, docs/design/android-ui.md section 5.9: the grouped list, the theme choice and the language row. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = Files.createTempDirectory("ui").toFile()
    private val themes = ThemePreferenceStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            dir.resolve("ui_settings.preferences_pb")
        },
    )
    private val attemptStore = InMemoryAttemptStore()
    private val bio = BiometricInteractor(
        FakeKeyfiles(),
        FakeCrypto(attemptStore),
        FakeBiometricKeys(),
        SessionManager(),
        FailedAttempts(attemptStore, FakeClock()),
    )
    private val opened = mutableListOf<String>()

    private fun show(restoration: StateRestorationTester? = null) {
        val content = @androidx.compose.runtime.Composable {
            Themed {
                SettingsScreen(
                    SettingsSources(bio, themes, { false }, { false }, { null }),
                    SettingsNav(
                        onBackup = { opened += "backup" },
                        onLock = { opened += "lock" },
                        onChangePassword = { opened += "password" },
                        onEnableBio = { opened += "bio" },
                        onTags = { opened += "tags" },
                        onTrash = { opened += "trash" },
                    ),
                )
            }
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
    }

    @Test
    fun everyRowLeadsWhereItSays() {
        show()
        val rows = listOf(UiTags.HOME_LOCK, UiTags.HOME_CHANGE_PASSWORD, UiTags.SETTINGS_BACKUP, UiTags.SETTINGS_TAGS)
        for (tag in rows) {
            compose.onNodeWithTag(tag).performClick()
        }
        // A tab: it has a title and no way back of its own.
        compose.onNodeWithTag(UiTags.TOP_BAR_BACK).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("lock", "password", "backup", "tags"), opened) }
    }

    @Test
    fun theThemeChoiceIsStoredAndItsDialogSurvivesARecreation() {
        val restoration = StateRestorationTester(compose)
        show(restoration)
        compose.onNodeWithTag(UiTags.SETTINGS_THEME).performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag(UiTags.THEME_PREFIX + "dark").performClick()
        compose.awaitIdleUntil { runBlocking { themes.mode.first() } == ThemeMode.DARK }
    }

    @Test
    fun theLanguageRowIsShownFromApi33() {
        show()
        // Robolectric runs SDK 36 here (robolectric.properties).
        compose.onNodeWithTag(UiTags.SETTINGS_LANGUAGE).performClick()
        compose.onNodeWithTag(UiTags.LANGUAGE_PREFIX + "en").assertExists()
        compose.onNodeWithTag(UiTags.LANGUAGE_PREFIX + "system").assertExists()
    }
}
