package app.privatediary.ui

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.data.DatabaseHolder
import app.privatediary.openSettings
import app.privatediary.security.KeystoreKeys
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.waitForTag
import java.io.File
import java.security.KeyStore
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.1 / 6.2 on the phone, with real files: keyfile (keyfile.json or .prev) × database file at startup.
 *
 * - yes / yes: lock screen.  - no / no: onboarding.
 * - no / yes: explanation screen; nothing is deleted until the user types XOÁ; then the database, the attachments
 *   folder and the old fingerprint key are deleted and onboarding starts. Never a crash.
 * - yes / no: after the unlock, "diary data not found"; an empty database only when the user agrees.
 */
@RunWith(AndroidJUnit4::class)
class StartupCasesInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val session get() = TestApp.get<SessionManager>()
    private val dbFile get() = TestApp.context.getDatabasePath(DatabaseHolder.FILE_NAME)
    private val attachments get() = File(TestApp.context.noBackupFilesDir, "att")

    @Before
    fun setUp() {
        TestApp.reset()
        deleteBioKey()
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
        deleteBioKey()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun present(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun unlockWith(password: String) {
        compose.waitForTag(UiTags.LOCK_SCREEN)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
    }

    /** An old diary whose keyfile is gone: its database, an attachment and the old fingerprint key remain. */
    private fun orphanedDiary() {
        TestApp.installKeyfile()
        for (name in listOf("keyfile.json", "keyfile.json.prev", "keyfile.json.tmp")) {
            File(TestApp.context.noBackupFilesDir, name).delete()
        }
        File(attachments, "old.bin").apply { parentFile?.mkdirs() }.writeBytes(ByteArray(64))
        assertTrue(dbFile.exists())
    }

    @Test
    fun keyfileAndDatabaseShowTheLockScreen() {
        val installed = TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_SCREEN)
        assertFalse(present(UiTags.KEY_MISSING))
        unlockWith(installed.password)
        compose.openSettings()
        assertFalse(present(UiTags.DB_MISSING))
        assertEquals(SessionState.Unlocked, session.state.value)
    }

    @Test
    fun onlyThePreviousKeyfileStillShowsTheLockScreen() {
        val installed = TestApp.installKeyfile()
        val dir = TestApp.context.noBackupFilesDir
        assertTrue(File(dir, "keyfile.json").renameTo(File(dir, "keyfile.json.prev")))
        launch()
        compose.waitForTag(UiTags.LOCK_SCREEN)
        assertFalse(present(UiTags.KEY_MISSING))
        unlockWith(installed.password)
        compose.openSettings()
    }

    @Test
    fun noKeyfileAndNoDatabaseStartOnboarding() {
        launch()
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        assertFalse(present(UiTags.KEY_MISSING))
        assertFalse(dbFile.exists())
    }

    @Test
    fun databaseWithoutKeyfileExplainsAndDeletesOnlyAfterTheWordIsTyped() {
        orphanedDiary()
        createBioKey()
        launch()
        compose.waitForTag(UiTags.KEY_MISSING)
        assertFalse(present(UiTags.INTRO_CONTINUE), "not onboarding over an old diary")
        assertTrue(dbFile.exists(), "nothing is deleted by itself")
        assertTrue(File(attachments, "old.bin").exists())
        assertTrue(hasBioKey())

        // SPEC 7.5, decision F (phase 4b-3): "restore from a backup" is there, and like the wipe it is enabled only
        // once the word is typed, since it also deletes the old data first.
        compose.onNodeWithTag(UiTags.KEY_MISSING_WIPE).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.KEY_MISSING_RESTORE).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.KEY_MISSING_CONFIRM).performTextReplacement("XOA")
        compose.onNodeWithTag(UiTags.KEY_MISSING_WIPE).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.KEY_MISSING_RESTORE).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.KEY_MISSING_CONFIRM).performTextReplacement("XO\u00C1")
        compose.onNodeWithTag(UiTags.KEY_MISSING_RESTORE).assertIsEnabled()
        compose.onNodeWithTag(UiTags.KEY_MISSING_WIPE).performClick()

        compose.waitForTag(UiTags.INTRO_CONTINUE)
        assertFalse(dbFile.exists(), "the old database is deleted")
        assertFalse(attachments.exists(), "the attachments folder is deleted")
        assertFalse(hasBioKey(), "the old KEK_bio is deleted")
    }

    @Test
    fun theWipeWorksWithoutAFingerprintKeyAndThenOnboardingCreatesANewDiary() {
        orphanedDiary()
        assertFalse(hasBioKey())
        launch()
        compose.waitForTag(UiTags.KEY_MISSING)
        compose.onNodeWithTag(UiTags.KEY_MISSING_CONFIRM).performTextReplacement("xo\u0301a") // NFD, lower case
        compose.onNodeWithTag(UiTags.KEY_MISSING_WIPE).performClick()
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        assertFalse(dbFile.exists())
    }

    @Test
    fun theOrphanedDiaryScreenSurvivesARelaunch() {
        orphanedDiary()
        launch()
        compose.waitForTag(UiTags.KEY_MISSING)
        scenario?.close()
        launch()
        compose.waitForTag(UiTags.KEY_MISSING)
        assertTrue(dbFile.exists())
    }

    @Test
    fun keyfileWithoutDatabaseAsksBeforeCreatingAnEmptyOne() {
        val installed = TestApp.installKeyfile(withDatabase = false)
        launch()
        unlockWith(installed.password)
        compose.waitForTag(UiTags.DB_MISSING, timeoutMs = 30_000)
        assertFalse(present(UiTags.TIMELINE_SETTINGS), "not the home screen")
        assertFalse(dbFile.exists(), "no database is created without the user's consent")

        compose.onNodeWithTag(UiTags.DB_MISSING_CREATE).performClick()
        compose.openSettings()
        assertTrue(dbFile.exists())
    }

    @Test
    fun keyfileWithoutDatabaseCanLockAgainWithoutCreatingAnything() {
        val installed = TestApp.installKeyfile(withDatabase = false)
        launch()
        unlockWith(installed.password)
        compose.waitForTag(UiTags.DB_MISSING, timeoutMs = 30_000)
        compose.onNodeWithTag(UiTags.DB_MISSING_LOCK).performClick()
        compose.waitForTag(UiTags.LOCK_SCREEN)
        assertEquals(SessionState.Locked, session.state.value)
        assertTrue(session.awaitCleanup(10_000))
        assertFalse(dbFile.exists())
    }

    // --- The production KEK_bio alias, created without user authentication for this test only ---

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun hasBioKey() = keyStore().containsAlias(KeystoreKeys.ALIAS)

    private fun deleteBioKey() {
        keyStore().run { if (containsAlias(KeystoreKeys.ALIAS)) deleteEntry(KeystoreKeys.ALIAS) }
    }

    /** TEST ONLY: a key under the production alias that needs no fingerprint, so the phone needs none enrolled. */
    private fun createBioKey() {
        KeystoreKeys(KeystoreKeys.ALIAS, { alias, strongBox ->
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setIsStrongBoxBacked(strongBox)
                .build()
        }).createKey()
        assertTrue(hasBioKey())
    }
}
