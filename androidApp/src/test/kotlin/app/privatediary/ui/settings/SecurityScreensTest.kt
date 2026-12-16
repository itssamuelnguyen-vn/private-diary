package app.privatediary.ui.settings

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.LockSettings
import app.privatediary.data.MemoryDataStore
import app.privatediary.domain.FailureWipe
import app.privatediary.domain.FakeCrypto
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.domain.FixtureSodium
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.domain.PasswordGate
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.WipeDiary
import app.privatediary.domain.dummyKeyfile
import app.privatediary.domain.testKeeper
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.onboarding.KeepScreenOn
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.2, 4.15, 6.3: the screens that delete everything or replace the recovery key, all behind the password. */
@RunWith(AndroidJUnit4::class)
class SecurityScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dispatcher = UnconfinedTestDispatcher()
    private val store = InMemoryAttemptStore()
    private val attempts = FailedAttempts(store, FakeClock())
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles()
    private val crypto = FakeCrypto(store).apply {
        rotated = {
            // TEST FIXTURE ONLY — not a real secret
            KeyfileService.RotatedRecovery(dummyKeyfile(), RecoveryKey.generate(FixtureSodium), ByteArray(32) { 4 })
        }
    }
    private val keeper = testKeeper(FakeSecureSettings(), session, keyfiles, dispatcher)
    private val unlock = UnlockInteractor(keyfiles, crypto, attempts, session, keeper, dispatcher)
    private val lock = LockSettings(MemoryDataStore())

    private fun typePassword() {
        compose.onNodeWithTag(UiTags.CHECK_PASSWORD).performScrollTo().performTextInput("bất kỳ")
        compose.onNodeWithTag(UiTags.CHECK_SUBMIT).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun deletingEverythingNeedsThePasswordAndOneMoreYes() {
        val proofs = mutableListOf<Reauthenticated>()
        val vm = ReauthViewModel(unlock)
        compose.setContent { Themed { DeleteAllScreen(vm, proofs::add, onBack = {}) } }
        crypto.passwordCorrect = false
        typePassword()
        compose.onNodeWithTag(UiTags.CHECK_ERROR).assertExists()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).assertDoesNotExist()
        crypto.passwordCorrect = true
        typePassword()
        compose.awaitIdleUntil { compose.onAllNodes(app.privatediary.ui.hasTagPrefix(UiTags.DIALOG_CONFIRM))
            .fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, proofs.size, "deleted before the last question")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, proofs.size)
        typePassword()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.runOnIdle { assertTrue(proofs.single().isUnused) }
    }

    @Test
    fun deletingAfterTwentyFailuresIsTurnedOnAndOffWithThePassword() {
        var done = 0
        val vm = ReauthViewModel(unlock)
        compose.setContent { Themed { WipeAfterFailuresScreen(vm, lock, onDone = { done++ }) } }
        // The texts name the number themselves.
        assertEquals(20, FailureWipe.FAILURES)
        compose.onNodeWithText("cannot be undone", substring = true).assertExists()
        typePassword()
        compose.awaitIdleUntil { done == 1 }
        assertEquals(true, runBlocking { lock.wipeAfterFailures.first() })
        typePassword()
        compose.awaitIdleUntil { done == 2 }
        assertEquals(false, runBlocking { lock.wipeAfterFailures.first() })
    }

    @Test
    fun theWipingScreenOffersToTryAgainOnlyAfterAFailure() {
        var retries = 0
        compose.setContent { Themed { WipingScreen(WipeDiary.State.Unfinished("IO/x")) { retries++ } } }
        compose.onNodeWithTag(UiTags.WIPING_ERROR).assertExists()
        compose.onNodeWithTag(UiTags.WIPING_RETRY).performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun theScreenStaysOnWhileOneOfTwoOverlappingScreensNeedsIt() {
        var old by mutableStateOf(true)
        var new by mutableStateOf(false)
        compose.setContent {
            if (old) KeepScreenOn()
            if (new) KeepScreenOn()
        }
        fun on() = compose.runOnIdle {
            compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        }
        assertTrue(on())
        new = true
        assertTrue(on())
        old = false
        assertTrue(on(), "the screen that goes last took it away")
        new = false
        assertEquals(false, on())
    }

    @Test
    fun aNewRecoveryKeyIsShownTypedBackAndFollowedByABackup() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
        val newKey = NewRecoveryKey(
            keyfiles, crypto, session, PasswordGate(attempts, dispatcher), keeper, dispatcher,
            randomBytes = FixtureSodium::randomBytes,
            constantTimeEquals = { a, b -> a.contentEquals(b) },
        )
        val vm = NewRecoveryKeyViewModel(newKey)
        var backups = 0
        compose.setContent { Themed { NewRecoveryKeyScreen(vm, onBackup = { backups++ }, onDone = {}) } }
        typePassword()
        compose.awaitIdleUntil { vm.groups.size == 14 }
        val groups = vm.groups
        // In the background it is hidden, and only the password brings it back.
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithTag(UiTags.RECOVERY_GROUP_PREFIX + "0", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL_PASSWORD).performTextInput("bất kỳ")
        compose.onNodeWithTag(UiTags.RECOVERY_REVEAL).performClick()
        compose.awaitIdleUntil { vm.groups == groups }
        compose.onNodeWithTag(UiTags.RECOVERY_CONTINUE).performScrollTo().performClick()
        val (i, j) = checkNotNull(vm.confirmationIndices)
        compose.onNodeWithTag(UiTags.CONFIRM_INPUT_PREFIX + i).performTextInput(groups[i])
        compose.onNodeWithTag(UiTags.CONFIRM_INPUT_PREFIX + j).performTextInput(groups[j])
        assertEquals(0, keyfiles.writes)
        compose.onNodeWithTag(UiTags.CONFIRM_SUBMIT).performClick()
        compose.awaitIdleUntil { vm.done }
        assertEquals(1, keyfiles.writes)
        compose.onNodeWithTag(UiTags.NEW_KEY_BACKUP).performClick()
        compose.runOnIdle { assertEquals(1, backups) }
    }
}
