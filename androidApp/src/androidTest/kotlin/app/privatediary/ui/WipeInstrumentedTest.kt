package app.privatediary.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.LockSettings
import app.privatediary.data.reminder.ReminderScheduler
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.Reminders
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.WipeMarker
import app.privatediary.openSettings
import app.privatediary.security.AttemptRecord
import app.privatediary.security.AttemptStore
import app.privatediary.security.MonotonicClock
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import app.privatediary.waitForTag
import java.io.File
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 3e-1 on the phone (SPEC 4.1, 4.2, 4.15): "delete all data" from Settings and after 20 wrong passwords, with the
 * real files, WorkManager and settings; a wipe that was cut short, with and without the keyfile.
 */
@RunWith(AndroidJUnit4::class)
class WipeInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val context = TestApp.context
    private val dbFile get() = context.getDatabasePath(DatabaseHolder.FILE_NAME)
    private val photo get() = File(context.noBackupFilesDir, "att/old.bin")
    private val marker = WipeMarker(context.noBackupFilesDir)

    @Before
    fun setUp() = reset()

    @After
    fun tearDown() {
        scenario?.close()
        reset()
    }

    private fun reset() {
        marker.clear()
        TestApp.reset()
        runBlocking {
            TestApp.get<LockSettings>().setTimeoutSec(LockSettings.DEFAULT_TIMEOUT_SEC)
            TestApp.get<LockSettings>().setWipeAfterFailures(false, Reauthenticated())
            TestApp.get<Reminders>().turnOff()
            TestApp.get<ThemePreferenceStore>().set(ThemeMode.SYSTEM)
        }
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun photoFile() = photo.apply { parentFile?.mkdirs() }.writeBytes(ByteArray(64))

    private fun typeOnLockScreen(password: String) {
        compose.waitForTag(UiTags.LOCK_SCREEN)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
    }

    /** Settings other than the defaults, so that the test sees them go. */
    private fun useTheApp() = runBlocking {
        TestApp.get<LockSettings>().setTimeoutSec(300)
        TestApp.get<Reminders>().turnOn(LocalTime.of(3, 0))
        TestApp.get<ThemePreferenceStore>().set(ThemeMode.DARK)
        photoFile()
    }

    private fun assertLikeNew() {
        compose.waitForTag(UiTags.INTRO_CONTINUE, 30_000)
        val names = context.noBackupFilesDir.listFiles().orEmpty().map { it.name }
        assertEquals(emptyList(), names.filterNot { it.startsWith("androidx.work") }, "left in no_backup")
        assertFalse(dbFile.exists())
        assertEquals(emptyList(), context.databaseList().filter { it.startsWith(DatabaseHolder.FILE_NAME) })
        runBlocking {
            assertEquals(30, TestApp.get<LockSettings>().timeoutSec.first())
            assertFalse(TestApp.get<LockSettings>().wipeAfterFailures.first())
            assertNull(TestApp.get<Reminders>().time())
            assertNull(ReminderScheduler(context).planned())
            assertEquals(ThemeMode.SYSTEM, TestApp.get<ThemePreferenceStore>().mode.first())
            assertEquals(AttemptRecord.NONE, TestApp.get<AttemptStore>().load())
        }
    }

    @Test
    fun deletingEverythingFromSettingsLeavesTheAppLikeNew() {
        val installed = TestApp.installKeyfile()
        useTheApp()
        launch()
        typeOnLockScreen(installed.password)
        compose.openSettings()
        compose.onNodeWithTag(UiTags.SETTINGS_DELETE_ALL).performScrollTo().performClick()
        compose.waitForTag(UiTags.CHECK_PASSWORD)
        compose.onNodeWithTag(UiTags.CHECK_PASSWORD).performScrollTo().performTextReplacement(installed.password)
        compose.onNodeWithTag(UiTags.CHECK_SUBMIT).performScrollTo().performClick()
        compose.waitForTag(UiTags.DIALOG_CONFIRM, 30_000)
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        assertLikeNew()
    }

    @Test
    fun theTwentiethWrongPasswordDeletesEverythingOnlyWhenTurnedOn() {
        TestApp.installKeyfile()
        val clock = TestApp.get<MonotonicClock>()
        // 19 failures whose lockout is over.
        val nineteen = AttemptRecord(19, clock.elapsedRealtimeMs() - 3_600_000, clock.bootCount())
        runBlocking { TestApp.get<AttemptStore>().save(nineteen) }
        launch()
        typeOnLockScreen(TestApp.randomPassword())
        compose.waitForTag(UiTags.LOCK_ERROR, 30_000)
        assertTrue(dbFile.exists(), "deleted although the option is off")

        useTheApp()
        runBlocking {
            TestApp.get<LockSettings>().setWipeAfterFailures(true, Reauthenticated())
            TestApp.get<AttemptStore>().save(nineteen)
        }
        scenario?.close()
        launch()
        typeOnLockScreen(TestApp.randomPassword())
        assertLikeNew()
    }

    @Test
    fun aWipeCutShortAfterTheKeyfileGoesOnAtTheNextStart() {
        TestApp.installKeyfile()
        useTheApp()
        marker.set()
        File(context.noBackupFilesDir, "keyfile.json").delete()
        launch()
        assertLikeNew()
    }

    @Test
    fun aWipeCutShortBeforeItDeletesNothing() {
        val installed = TestApp.installKeyfile()
        photoFile()
        marker.set()
        TestApp.get<StartupCheck>().forgetStaleWipe() // what a new process does (WipeDiary); this one keeps running
        launch()
        compose.waitForTag(UiTags.LOCK_SCREEN)
        assertFalse(marker.exists())
        assertTrue(dbFile.exists() && photo.exists())
        typeOnLockScreen(installed.password)
        compose.waitForTag(UiTags.TAB_SETTINGS, 30_000)
    }
}
