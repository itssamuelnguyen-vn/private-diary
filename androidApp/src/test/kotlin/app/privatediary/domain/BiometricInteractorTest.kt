package app.privatediary.domain

import app.privatediary.security.BiometricKeyException
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException
import java.security.InvalidKeyException
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * Fingerprint unlock (SPEC 6.3, review finding 1): whatever the Keystore throws, the interactor returns a result and
 * never lets an exception reach the lock screen. Only an invalidated or missing key removes the `bio` slot.
 */
class BiometricInteractorTest {
    private val store = InMemoryAttemptStore()
    private val attempts = FailedAttempts(store, FakeClock())
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles().apply { keyfile = dummyKeyfile().withBio(FakeBiometricKeys.slot()) }
    private val keys = FakeBiometricKeys()
    private val bio = BiometricInteractor(keyfiles, FakeCrypto(store), keys, session, attempts)

    /** What review finding 1 lists, plus the generic runtime failures a vendor Keystore may throw. */
    private val unexpected = listOf(
        ProviderException("keystore2 died"),
        KeyStoreException("system error"),
        UnrecoverableKeyException("corrupt"),
        InvalidKeyException("other cause"),
        IllegalArgumentException("bio slot belongs to another key alias"),
        IllegalStateException("not initialised"),
        BiometricKeyException.Failed(),
        BiometricKeyException.AuthenticationFailed(),
        RuntimeException("anything"),
    )

    @Test
    fun anyKeystoreErrorWhilePreparingIsAResultNotACrash() {
        for (error in unexpected) {
            keys.decryptError = error
            val result = bio.prepareUnlock()
            assertIs<BiometricInteractor.Prepared.Failed>(result, error.javaClass.name)
            assertTrue(result.code.isNotBlank())
            assertNotNull(keyfiles.keyfile?.bio, "an unexpected error must not remove the slot")
        }
        assertTrue(bio.failedThisProcess, "after a failure the prompt must not start by itself again")
    }

    @Test
    fun anyKeystoreErrorAfterThePromptIsAResultAndTheAppStaysLocked() = runTest {
        for (error in unexpected) {
            keys.unwrapError = null
            val ready = assertIs<BiometricInteractor.Prepared.Ready>(bio.prepareUnlock())
            keys.unwrapError = error
            val result = bio.finishUnlock(ready, FakeBiometricKeys.token())
            assertIs<BiometricInteractor.Finished.Failed>(result, error.javaClass.name)
            assertEquals(SessionState.Locked, session.state.value)
        }
    }

    @Test
    fun unreadableKeyfileWhilePreparingIsAFailure() {
        keyfiles.readError = CryptoException.MalformedKeyfile("broken")
        assertIs<BiometricInteractor.Prepared.Failed>(bio.prepareUnlock())
        assertFalse(bio.isEnabled())
    }

    @Test
    fun invalidatedKeyRemovesTheSlotAndTheKey() {
        keys.decryptError = BiometricKeyException.KeyInvalidated()
        assertIs<BiometricInteractor.Prepared.Invalidated>(bio.prepareUnlock())
        assertNull(keyfiles.keyfile?.bio)
        assertEquals(1, keys.deletes)
    }

    @Test
    fun slotRemovalThatCannotBeWrittenIsAFailureNotACrash() {
        keys.decryptError = BiometricKeyException.KeyMissing()
        keyfiles.writeError = CryptoException.KeyfileWriteFailed("disk full")
        assertIs<BiometricInteractor.Prepared.Failed>(bio.prepareUnlock())
    }

    @Test
    fun disableFromTheLockScreenNeedsNoSecretAndReportsFailures() {
        assertNull(bio.disable())
        assertNull(keyfiles.keyfile?.bio)
        keyfiles.keyfile = dummyKeyfile().withBio(FakeBiometricKeys.slot())
        keyfiles.writeError = CryptoException.KeyfileWriteFailed("disk full")
        assertNotNull(bio.disable(), "a write failure is reported as an error code, not thrown")
        keyfiles.writeError = null
        keys.deleteError = KeyStoreException("busy")
        assertNotNull(bio.disable())
        assertNull(keyfiles.keyfile?.bio, "the slot is gone even if deleting the Keystore key failed")
    }

    @Test
    fun successOpensTheSessionAndResetsTheCounter() = runTest {
        attempts.beforeAttempt()
        val ready = assertIs<BiometricInteractor.Prepared.Ready>(bio.prepareUnlock())
        assertIs<BiometricInteractor.Finished.Unlocked>(bio.finishUnlock(ready, FakeBiometricKeys.token()))
        assertEquals(SessionState.Unlocked, session.state.value)
        assertEquals(0, store.stored.failures)
    }

    @Test
    fun counterThatCannotBeResetDoesNotBlockAFingerprintUnlock() = runTest {
        // Review finding 9: the attempt store failing after a successful unlock must not crash the app.
        val failing = object : app.privatediary.security.AttemptStore by store {
            override suspend fun save(record: app.privatediary.security.AttemptRecord) = throw IOException("corrupt")

            override suspend fun update(
                transform: (app.privatediary.security.AttemptRecord) -> app.privatediary.security.AttemptRecord,
            ) = throw IOException("corrupt")
        }
        val failingAttempts = FailedAttempts(failing, FakeClock())
        val interactor = BiometricInteractor(keyfiles, FakeCrypto(store), keys, session, failingAttempts)
        val ready = assertIs<BiometricInteractor.Prepared.Ready>(interactor.prepareUnlock())
        assertIs<BiometricInteractor.Finished.Unlocked>(interactor.finishUnlock(ready, FakeBiometricKeys.token()))
    }

    @Test
    fun lockDuringThePromptKeepsTheAppLockedAndWipesTheDek() = runTest {
        // Review finding 3: screen off while BiometricPrompt / unwrap is running.
        val ready = assertIs<BiometricInteractor.Prepared.Ready>(bio.prepareUnlock())
        session.lock()
        assertIs<BiometricInteractor.Finished.Interrupted>(bio.finishUnlock(ready, FakeBiometricKeys.token()))
        assertEquals(SessionState.Locked, session.state.value)
        assertTrue(keys.unwrapped.single().all { it == 0.toByte() }, "the unwrapped DEK must be wiped")
    }

    @Test
    fun enablingNeedsAFreshPasswordProofThatWorksOnce() {
        // Review finding 2: the proof comes from UnlockInteractor.reauthenticate (counted) or onboarding.
        val proof = Reauthenticated()
        bio.prepareEnable(proof)
        bio.prepareEnable(proof) // a cancelled prompt can be retried with the same proof
        session.open(ByteArray(32) { 5 }, session.lockGeneration())
        keyfiles.keyfile = dummyKeyfile()
        bio.finishEnable(FakeBiometricKeys.token(), proof)
        assertNotNull(keyfiles.keyfile?.bio)
        assertFailsWith<IllegalStateException> { bio.prepareEnable(proof) }
        assertFailsWith<IllegalStateException> { bio.finishEnable(FakeBiometricKeys.token(), proof) }
        assertEquals(2, keys.creates)
    }
}
