package app.privatediary.security

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.openSettings
import app.privatediary.domain.BiometricInteractor
import app.privatediary.shared.crypto.keyfile.BioSlot
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.ui.UiTags
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Review finding 1 on the phone: a `bio` slot the real Keystore cannot use (here: another key alias, which
 * `KeystoreKeys.decryptCipher` rejects with an IllegalArgumentException) must not crash the lock screen. The password
 * still works, and "turn off fingerprint unlock" removes the slot without unlocking first.
 */
@RunWith(AndroidJUnit4::class)
class BiometricFailureInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
    }

    private fun installWithBrokenBioSlot(): TestApp.Installed {
        val installed = TestApp.installKeyfile()
        val store = TestApp.keyfileStore()
        val broken = BioSlot("not_${KeystoreKeys.ALIAS}", ByteArray(12), ByteArray(48))
        store.write(KeyfileService().setBio(store.read().keyfile, broken))
        return installed
    }

    @Test
    fun brokenFingerprintSlotNeverCrashesAndCanBeTurnedOffFromTheLockScreen() {
        installWithBrokenBioSlot()
        // What the lock screen does by itself on a phone with a strong biometric; never throws. A separate instance:
        // a failure marks its interactor "failed in this process" (SPEC 4.2), and the app's own one must still try
        // once so the lock screen shows the error (device run 2026-12-04).
        val probe = BiometricInteractor(TestApp.get(), TestApp.get(), TestApp.get(), TestApp.get(), TestApp.get())
        assertEquals(BiometricInteractor.Prepared.Failed::class, probe.prepareUnlock()::class)
        assertEquals(false, TestApp.get<BiometricInteractor>().failedThisProcess)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.LOCK_DISABLE_BIO)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).assertExists()
        if (BiometricUnlock.isStrongAvailable(TestApp.context)) {
            compose.waitForTag(UiTags.LOCK_ERROR)
            assertEquals(0, compose.onAllNodesWithTag(UiTags.LOCK_USE_BIO).fetchSemanticsNodes().size)
        }
        assertNotNull(TestApp.keyfileStore().read().keyfile.bio, "an unexpected error keeps the slot")

        compose.onNodeWithTag(UiTags.LOCK_DISABLE_BIO).performClick()
        compose.waitUntil(10_000) { TestApp.keyfileStore().read().keyfile.bio == null }
        assertNull(TestApp.keyfileStore().read().keyfile.bio)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(UiTags.LOCK_DISABLE_BIO).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun passwordStillUnlocksWithABrokenFingerprintSlot() {
        val installed = installWithBrokenBioSlot()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(installed.password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
        compose.openSettings()
        assertEquals(SessionState.Unlocked, TestApp.get<SessionManager>().state.value)
        assertEquals(0, runBlocking { TestApp.get<FailedAttempts>().failures() })
    }
}
