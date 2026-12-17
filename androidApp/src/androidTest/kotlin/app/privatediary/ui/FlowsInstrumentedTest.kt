package app.privatediary.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.hasTestTagPrefix
import app.privatediary.openSettings
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.FailedAttempts
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import app.privatediary.textOfTag
import app.privatediary.waitForTag
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 10.2 "Compose UI test": onboarding, unlock (password, recovery key), lockout, change password, lock. */
@RunWith(AndroidJUnit4::class)
class FlowsInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val session get() = TestApp.get<SessionManager>()

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun type(tag: String, text: String) = compose.onNodeWithTag(tag).performTextReplacement(text)

    private fun click(tag: String) = compose.onNodeWithTag(tag).performClick()

    /** For a button the open keyboard covers: the screen scrolls to it, as the user would. */
    private fun scrollAndClick(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    private fun unlockWith(password: String) {
        compose.waitForTag(UiTags.LOCK_SCREEN)
        type(UiTags.LOCK_PASSWORD, password)
        click(UiTags.LOCK_SUBMIT)
    }

    @Test
    fun onboardingWritesAValidKeyfileAndOpensTheSession() {
        launch()
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        click(UiTags.INTRO_CONTINUE)

        val password = TestApp.randomPassword()
        type(UiTags.PASSWORD, password)
        type(UiTags.PASSWORD_CONFIRM, password)
        click(UiTags.PASSWORD_SUBMIT)

        compose.waitForTag(UiTags.RECOVERY_CONTINUE, timeoutMs = 30_000)
        val groups = (0 until 14).map { compose.textOfTag(UiTags.RECOVERY_GROUP_PREFIX + it) }
        assertTrue(groups.all { it.length == 4 })
        compose.onNodeWithTag(UiTags.RECOVERY_REMINDER).assertExists()
        compose.waitForIdle() // the navigation transition has ended: only this screen is composed
        // Your requirement 4 and SPEC 4.1: no copy, print or PDF action. The only clickable element is "continue",
        // and the groups are plain text (not selectable, so no long-press copy either).
        val clickable = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.TestTag) }
        assertEquals(listOf<String?>(UiTags.RECOVERY_CONTINUE), clickable)
        val copyable = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CopyText))
        assertEquals(0, copyable.fetchSemanticsNodes().size)
        click(UiTags.RECOVERY_CONTINUE)

        compose.waitForTag(UiTags.CONFIRM_SUBMIT)
        val inputs = compose.onAllNodes(hasTestTagPrefix(UiTags.CONFIRM_INPUT_PREFIX)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.TestTag] }
        assertEquals(2, inputs.toSet().size)
        // A wrong group is refused and nothing is written.
        type(inputs[0], "ZZZZ")
        type(inputs[1], "ZZZZ")
        click(UiTags.CONFIRM_SUBMIT)
        compose.waitForTag(UiTags.CONFIRM_ERROR)
        assertTrue(!TestApp.keyfileStore().exists())
        for (tag in inputs) {
            type(tag, groups[tag.removePrefix(UiTags.CONFIRM_INPUT_PREFIX).toInt()].lowercase())
        }
        click(UiTags.CONFIRM_SUBMIT)

        // Fingerprint step only appears on phones with a strong biometric; skip it either way.
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag(UiTags.BIO_SKIP).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag(UiTags.TAB_SETTINGS).fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodesWithTag(UiTags.BIO_SKIP).fetchSemanticsNodes().isNotEmpty()) click(UiTags.BIO_SKIP)
        compose.openSettings()
        assertEquals(SessionState.Unlocked, session.state.value)

        val loaded = TestApp.keyfileStore().read()
        assertEquals(KeyfileSource.MAIN, loaded.keyfile.let { loaded.source })
        val dek = Password.fromChars(password).use { KeyfileService().unlockWithPassword(loaded.keyfile, it) }
        session.withDek { assertContentEquals(it, dek) }
    }

    @Test
    fun wrongThenRightPasswordUnlocksAndTheLockButtonReturnsToTheLockScreen() {
        val installed = TestApp.installKeyfile()
        launch()
        unlockWith(TestApp.randomPassword())
        compose.waitForTag(UiTags.LOCK_ERROR)
        assertEquals(1, runBlocking { TestApp.get<FailedAttempts>().failures() })

        unlockWith(installed.password)
        compose.openSettings()
        assertEquals(0, runBlocking { TestApp.get<FailedAttempts>().failures() })
        session.withDek { assertContentEquals(installed.dek, it) }

        click(UiTags.HOME_LOCK)
        compose.waitForTag(UiTags.LOCK_SCREEN)
        assertEquals(SessionState.Locked, session.state.value)
        assertEquals(0, compose.onAllNodesWithTag(UiTags.HOME).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag(UiTags.TAB_SETTINGS).fetchSemanticsNodes().size)
    }

    @Test
    fun fiveWrongPasswordsLockTheScreenWithACountdown() {
        TestApp.installKeyfile()
        launch()
        repeat(5) {
            unlockWith(TestApp.randomPassword())
            compose.waitUntil(15_000) {
                runBlocking { TestApp.get<FailedAttempts>().failures() } == it + 1
            }
            // The counter goes up before Argon2id (review 1b #3) while the field stays disabled until Argon2id ends:
            // wait for the field to be enabled again (or for the lockout after the fifth try) before typing.
            if (it < 4) {
                val ready = hasTestTag(UiTags.LOCK_PASSWORD) and isEnabled()
                compose.waitUntil(15_000) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
            }
        }
        compose.waitForTag(UiTags.LOCKOUT)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).assertIsNotEnabled()
        assertTrue(runBlocking { TestApp.get<FailedAttempts>().remainingLockoutMs() } > 25_000)
    }

    @Test
    fun recoveryKeyUnlockRequiresANewPassword() {
        val installed = TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_USE_RECOVERY)
        click(UiTags.LOCK_USE_RECOVERY)

        val newPassword = TestApp.randomPassword()
        compose.waitForTag(UiTags.RECOVERY_INPUT)
        compose.onNodeWithTag(UiTags.RECOVERY_INPUT).performTextInput(installed.recoveryKey.lowercase())
        type(UiTags.PASSWORD, newPassword)
        type(UiTags.PASSWORD_CONFIRM, newPassword)
        scrollAndClick(UiTags.RECOVERY_SUBMIT)
        compose.openSettings()
        session.withDek { assertContentEquals(installed.dek, it) }

        val keyfile = TestApp.keyfileStore().read().keyfile
        Password.fromChars(newPassword).use { KeyfileService().unlockWithPassword(keyfile, it) }
        assertFailsWith<CryptoException.WrongPassword> {
            Password.fromChars(installed.password).use { KeyfileService().unlockWithPassword(keyfile, it) }
        }
    }

    @Test
    fun changePasswordReWrapsTheSameDek() {
        val installed = TestApp.installKeyfile()
        launch()
        unlockWith(installed.password)
        compose.openSettings()
        click(UiTags.HOME_CHANGE_PASSWORD)

        val newPassword = TestApp.randomPassword()
        compose.waitForTag(UiTags.CHANGE_OLD)
        type(UiTags.CHANGE_OLD, installed.password)
        type(UiTags.PASSWORD, newPassword)
        type(UiTags.PASSWORD_CONFIRM, newPassword)
        click(UiTags.CHANGE_SUBMIT)
        compose.waitForTag(UiTags.CHANGE_DONE, timeoutMs = 30_000)

        val keyfile = TestApp.keyfileStore().read().keyfile
        val dek = Password.fromChars(newPassword).use { KeyfileService().unlockWithPassword(keyfile, it) }
        assertContentEquals(installed.dek, dek)
    }

    @Test
    fun enablingTheFingerprintFromHomeAsksForTheCurrentPasswordAndCountsWrongOnes() {
        // Review finding 2: an open session is not enough to add the fingerprint slot.
        assumeTrue("needs a strong biometric", BiometricUnlock.isStrongAvailable(TestApp.context))
        val installed = TestApp.installKeyfile()
        launch()
        unlockWith(installed.password)
        compose.openSettings()
        click(UiTags.HOME_BIO_TOGGLE)
        compose.waitForTag(UiTags.BIO_REAUTH_PASSWORD)
        assertEquals(0, compose.onAllNodesWithTag(UiTags.BIO_ENABLE).fetchSemanticsNodes().size)
        type(UiTags.BIO_REAUTH_PASSWORD, TestApp.randomPassword())
        click(UiTags.BIO_REAUTH_SUBMIT)
        compose.waitForTag(UiTags.BIO_ERROR, timeoutMs = 30_000)
        assertEquals(1, runBlocking { TestApp.get<FailedAttempts>().failures() })
        assertEquals(null, TestApp.keyfileStore().read().keyfile.bio)
    }
}
