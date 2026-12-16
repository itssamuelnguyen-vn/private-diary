package app.privatediary.ui.settings

import android.Manifest
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.DisplaySettings
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.data.LockSettings
import app.privatediary.data.MemoryDataStore
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.FakeCrypto
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.domain.ReminderPlan
import app.privatediary.domain.ReminderTimes
import app.privatediary.domain.Reminders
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
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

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
    private val display = DisplaySettingsStore(FakeSecureSettings())
    private val lock = LockSettings(MemoryDataStore())
    private var reminderTime: LocalTime? = null
    private val reminders = Reminders(
        object : ReminderTimes {
            override suspend fun time() = reminderTime
            override suspend fun set(time: LocalTime?) {
                reminderTime = time
            }
        },
        object : ReminderPlan {
            override suspend fun planned(): Instant? = null
            override fun replace(at: Instant) = Unit
            override suspend fun planAfterThis(at: Instant) = Unit
            override fun cancel() = Unit
        },
    )

    private fun show(restoration: StateRestorationTester? = null) {
        val content = @androidx.compose.runtime.Composable {
            Themed {
                SettingsScreen(
                    SettingsSources(
                        bio, themes, { false }, { false }, { null }, display = display, reminders = reminders,
                        lock = lock, secure = FakeSecureSettings(),
                    ),
                    SettingsNav(
                        onBackup = { opened += "backup" },
                        onLock = { opened += "lock" },
                        onChangePassword = { opened += "password" },
                        onEnableBio = { opened += "bio" },
                        onTags = { opened += "tags" },
                        onTrash = { opened += "trash" },
                        onTemplates = { opened += "templates" },
                        onNewRecoveryKey = { opened += "key" },
                        onWipeAfterFailures = { opened += "wipe20" },
                        onDeleteAll = { opened += "delete" },
                        onExport = { opened += "export" },
                        onAbout = { opened += "about" },
                    ),
                )
            }
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
    }

    @Test
    fun everyRowLeadsWhereItSays() {
        show()
        val rows = listOf(
            UiTags.HOME_LOCK, UiTags.HOME_CHANGE_PASSWORD, UiTags.SETTINGS_BACKUP, UiTags.SETTINGS_TAGS,
            UiTags.SETTINGS_EXPORT, UiTags.SETTINGS_ABOUT,
        )
        for (tag in rows) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
        }
        // A tab: it has a title and no way back of its own.
        compose.onNodeWithTag(UiTags.TOP_BAR_BACK).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("lock", "password", "backup", "tags", "export", "about"), opened) }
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
    fun theDisplayAndWritingSettingsAreStoredAtOnce() {
        show()
        compose.onNodeWithTag(UiTags.SETTINGS_FONT_SIZE).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_FONT_SIZE + "_4").performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_WEEK_START).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_WEEK_START + "_2").performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_MOOD).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_ON_THIS_DAY).performScrollTo().performClick()
        compose.awaitIdleUntil { display.current.value == DisplaySettings(1.5f, DayOfWeek.SUNDAY, false, false) }
        compose.onNodeWithTag(UiTags.SETTINGS_TEMPLATES).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("templates"), opened) }
    }

    private fun lockTime() = runBlocking { lock.timeoutSec.first() }

    @Test
    fun theLockTimeIsChosenAndAtOnceWarnsFirst() {
        show()
        compose.onNodeWithTag(UiTags.SETTINGS_LOCK_TIME).performClick()
        compose.onNodeWithTag(UiTags.LOCK_TIME_PREFIX + "300").performClick()
        compose.awaitIdleUntil { lockTime() == 300 }
        compose.onNodeWithTag(UiTags.SETTINGS_LOCK_TIME).performClick()
        compose.onNodeWithTag(UiTags.LOCK_TIME_PREFIX + "0").performClick()
        compose.onNodeWithText("cannot add photos", substring = true).assertExists()
        assertEquals(300, lockTime(), "chosen before the warning was read")
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { lockTime() == 0 }
    }

    @Test
    fun theDangerousRowsOnlyLeadToTheirOwnScreen() {
        show()
        for (tag in listOf(UiTags.SETTINGS_NEW_KEY, UiTags.SETTINGS_WIPE_FAILURES, UiTags.SETTINGS_DELETE_ALL)) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("key", "wipe20", "delete"), opened) }
        assertEquals(false, runBlocking { lock.wipeAfterFailures.first() })
    }

    @Test
    fun theReminderAsksForThePermissionOnlyWhenTurnedOn() {
        val app = shadowOf(compose.activity.application)
        app.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        show()
        assertEquals(null, shadowOf(compose.activity).lastRequestedPermission)
        compose.onNodeWithTag(UiTags.SETTINGS_REMINDER).performScrollTo().performClick()
        compose.runOnIdle {
            val asked = shadowOf(compose.activity).lastRequestedPermission
            assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked.requestedPermissions.toList())
            assertEquals(null, reminderTime, "on before the user allowed it")
        }
    }

    @Test
    fun theReminderGoesOnAndOffOnceNotificationsAreAllowed() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        show()
        compose.onNodeWithTag(UiTags.SETTINGS_REMINDER).performScrollTo().performClick()
        compose.awaitIdleUntil { reminderTime == LocalTime.of(21, 30) }
        compose.onNodeWithTag(UiTags.SETTINGS_REMINDER_TIME).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.TIME_PICKER_CONFIRM).performClick()
        compose.onNodeWithTag(UiTags.SETTINGS_REMINDER).performScrollTo().performClick()
        compose.awaitIdleUntil { reminderTime == null }
    }

    @Test
    fun theWarningFollowsAndroidsNotificationSettings() {
        val allowed = shadowOf(compose.activity.getSystemService(NotificationManager::class.java))
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        reminderTime = LocalTime.of(6, 0)
        allowed.setNotificationsEnabled(false)
        show()
        compose.awaitIdleUntil { count(UiTags.SETTINGS_REMINDER_BLOCKED) == 1 }
        // The user allows them in Android and comes back, then the other way round.
        for (on in listOf(true, false)) {
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            allowed.setNotificationsEnabled(on)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.awaitIdleUntil { count(UiTags.SETTINGS_REMINDER_BLOCKED) == if (on) 0 else 1 }
        }
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun theLanguageRowIsShownFromApi33() {
        show()
        // Robolectric runs SDK 36 here (robolectric.properties).
        compose.onNodeWithTag(UiTags.SETTINGS_LANGUAGE).performClick()
        compose.onNodeWithTag(UiTags.LANGUAGE_PREFIX + "en").assertExists()
        compose.onNodeWithTag(UiTags.LANGUAGE_PREFIX + "system").assertExists()
    }
}
