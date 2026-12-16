package app.privatediary.ui.lock

import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.FailureWipe
import app.privatediary.domain.FakeCrypto
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.dummyKeyfile
import app.privatediary.domain.testKeeper
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import java.security.ProviderException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * Review finding 1 at the lock screen's coroutine boundary: a Keystore or prompt failure never crashes, hides the
 * fingerprint option for the rest of the process, keeps the password field, and the slot can be removed right
 * here without unlocking first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LockViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = InMemoryAttemptStore()
    private val clock = FakeClock()
    private val attempts = FailedAttempts(store, clock)
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles().apply { keyfile = dummyKeyfile().withBio(FakeBiometricKeys.slot()) }
    private val keys = FakeBiometricKeys()
    private val crypto = FakeCrypto(store)
    private val bio = BiometricInteractor(keyfiles, crypto, keys, session, attempts)
    private val unlock = UnlockInteractor(
        keyfiles, crypto, attempts, session,
        testKeeper(FakeSecureSettings(), session, keyfiles, dispatcher), dispatcher,
    )

    private fun viewModel() = LockViewModel(unlock, bio, clock, io = dispatcher)

    private val neverCalled: suspend (javax.crypto.Cipher) -> BiometricUnlock.Outcome = {
        error("BiometricPrompt must not open")
    }

    @BeforeTest
    fun setMain() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun unexpectedKeystoreErrorHidesTheFingerprintAndKeepsThePassword() = runTest(dispatcher) {
        keys.decryptError = ProviderException("keystore2 died")
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.bioUsable)
        vm.runBiometric(neverCalled)
        assertFalse(vm.bioUsable)
        assertIs<LockMessage.BioFailed>(vm.message)
        assertTrue(vm.canDisableBio, "the slot is still there and can be removed from the lock screen")
        assertFalse(viewModel().also { advanceUntilIdle() }.bioUsable, "no automatic prompt again in this process")
    }

    @Test
    fun aThrowingPromptIsCaughtAtTheBoundary() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.runBiometric { throw IllegalStateException("FragmentManager is already executing transactions") }
        assertFalse(vm.bioUsable)
        assertIs<LockMessage.BioFailed>(vm.message)
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun anErrorAfterThePromptIsCaughtToo() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        keys.unwrapError = IllegalArgumentException("bad length")
        vm.runBiometric { BiometricUnlock.Outcome.Success(it) }
        assertIs<LockMessage.BioFailed>(vm.message)
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun crashHandlerOfTheScreenScopeReportsInsteadOfCrashing() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onBiometricCrash(IllegalStateException("anything"))
        assertFalse(vm.bioUsable)
        assertIs<LockMessage.BioFailed>(vm.message)
    }

    @Test
    fun fingerprintCanBeTurnedOffFromTheLockScreen() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.canDisableBio)
        vm.disableBio()
        advanceUntilIdle()
        assertNull(keyfiles.keyfile?.bio)
        assertFalse(vm.canDisableBio)
        assertFalse(vm.bioUsable)
        assertEquals(LockMessage.BioDisabled, vm.message)
        assertEquals(1, keys.deletes)
    }

    @Test
    fun `while everything is being deleted nothing more can be typed`() = runTest(dispatcher) {
        // SPEC 4.2: the 20th failure.
        repeat(19) { attempts.beforeAttempt().also { clock.elapsedMs += 3_600_000 } }
        var wipes = 0
        val wiping = UnlockInteractor(
            keyfiles, crypto, attempts, session,
            testKeeper(FakeSecureSettings(), session, keyfiles, dispatcher), dispatcher,
            FailureWipe({ true }, attempts::failures) { wipes++ },
        )
        crypto.passwordCorrect = false
        val vm = LockViewModel(wiping, bio, clock, io = dispatcher)
        advanceUntilIdle()
        clock.elapsedMs += 3_600_000
        vm.submit(Password.fromChars("x".repeat(12))) // content irrelevant: the fake KDF ignores it
        advanceUntilIdle()
        assertEquals(1, wipes)
        assertTrue(vm.busy)
        assertNull(vm.message)
    }

    @Test
    fun `a wipe under way starts no fingerprint and takes no password`() = runTest(dispatcher) {
        val vm = LockViewModel(unlock, bio, clock, io = dispatcher, wiping = true)
        advanceUntilIdle()
        assertTrue(vm.busy)
        assertFalse(vm.bioUsable)
    }

    @Test
    fun `a wipe that was refused is told on the lock screen`() = runTest(dispatcher) {
        val vm = LockViewModel(unlock, bio, clock, io = dispatcher, takeRefusedWipe = { "IO/IOException" })
        assertEquals(LockMessage.WipeRefused("IO/IOException"), vm.message)
    }

    @Test
    fun fingerprintSuccessUnlocks() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        vm.runBiometric { BiometricUnlock.Outcome.Success(it) }
        assertEquals(SessionState.Unlocked, session.state.value)
        assertNull(vm.message)
    }
}
