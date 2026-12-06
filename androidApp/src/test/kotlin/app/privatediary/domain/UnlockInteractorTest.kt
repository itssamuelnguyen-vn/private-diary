package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.BioSlot
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import app.privatediary.shared.crypto.keyfile.LoadedKeyfile
import app.privatediary.shared.crypto.keyfile.PassSlot
import app.privatediary.shared.crypto.keyfile.RecoverySlot
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * Your requirement 2 (SPEC 4.2): the failure counter is incremented AND saved before Argon2id runs, and reset only
 * by a successful unlock, so killing the app during the KDF cannot be used to get free guesses.
 */
class UnlockInteractorTest {
    private val clock = FakeClock()
    private val store = InMemoryAttemptStore()
    private val attempts = FailedAttempts(store, clock)
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles()
    private val crypto = FakeCrypto(store)

    private fun interactor(dispatcher: TestDispatcher) =
        UnlockInteractor(keyfiles, crypto, attempts, session, dispatcher)

    private fun password() = Password.fromChars("x".repeat(12)) // content irrelevant: the fake KDF ignores it

    @Test
    fun counterIsSavedBeforeTheKdfAndKeptOnWrongPassword() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        val result = password().use { unlock.unlockWithPassword(it) }
        assertIs<UnlockInteractor.PasswordResult.Wrong>(result)
        assertEquals(listOf(1), crypto.failuresSeenByKdf, "the KDF ran before the failure was saved")
        assertEquals(1, store.stored.failures)
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun appKilledDuringTheKdfStillCountsTheAttempt() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.crashDuringKdf = true
        assertFailsWith<IllegalStateException> { password().use { unlock.unlockWithPassword(it) } }
        assertEquals(1, store.stored.failures)
    }

    @Test
    fun lockedOutNeverRunsTheKdf() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        repeat(5) { password().use { unlock.unlockWithPassword(it) } }
        val before = crypto.kdfRuns
        crypto.passwordCorrect = true
        val result = password().use { unlock.unlockWithPassword(it) }
        assertIs<UnlockInteractor.PasswordResult.LockedOut>(result)
        assertEquals(30_000L, result.remainingMs)
        assertEquals(before, crypto.kdfRuns)
    }

    @Test
    fun successResetsTheCounterOpensTheSessionAndTellsTheStore() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        repeat(3) { password().use { unlock.unlockWithPassword(it) } }
        crypto.passwordCorrect = true
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { unlock.unlockWithPassword(it) })
        assertEquals(0, store.stored.failures)
        assertEquals(SessionState.Unlocked, session.state.value)
        assertEquals(1, keyfiles.unlockSucceededCalls)
    }

    @Test
    fun wrongOldPasswordInChangePasswordCountsLikeTheLockScreen() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        val result = password().use { old -> password().use { new -> unlock.changePassword(old, new) } }
        assertIs<UnlockInteractor.PasswordResult.Wrong>(result)
        assertEquals(listOf(1), crypto.failuresSeenByKdf)
        assertEquals(0, keyfiles.writes)
    }

    @Test
    fun changePasswordWritesTheNewKeyfileAndResets() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = true
        val result = password().use { old -> password().use { new -> unlock.changePassword(old, new) } }
        assertIs<UnlockInteractor.PasswordResult.Success>(result)
        assertEquals(1, keyfiles.writes)
        assertEquals(0, store.stored.failures)
    }

    @Test
    fun lockDuringTheKdfKeepsTheAppLockedAndWipesTheDek() = runTest {
        // Review finding 3: power button pressed while Argon2id runs.
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.duringKdf = { session.lock() }
        val result = password().use { unlock.unlockWithPassword(it) }
        assertIs<UnlockInteractor.PasswordResult.Interrupted>(result)
        assertEquals(SessionState.Locked, session.state.value)
        assertTrue(crypto.deks.single().all { it == 0.toByte() }, "the derived DEK must be wiped")
    }

    @Test
    fun lockBeforeTheUnlockStartedDoesNotBlockIt() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        session.lock()
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { unlock.unlockWithPassword(it) })
        assertEquals(SessionState.Unlocked, session.state.value)
    }

    @Test
    fun dekIsWipedWhenAStepAfterTheKdfFails() = runTest {
        // Review finding 10.
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        keyfiles.unlockSucceededError = IOException("disk")
        assertFailsWith<IOException> { password().use { unlock.unlockWithPassword(it) } }
        assertTrue(crypto.deks.single().all { it == 0.toByte() })
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun reauthenticationCountsLikeTheLockScreenAndGivesAProofOnlyWhenRight() = runTest {
        // Review finding 2: enabling the fingerprint needs the current password, counted (SPEC 4.2).
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        assertIs<UnlockInteractor.PasswordResult.Wrong>(password().use { unlock.reauthenticate(it) })
        assertEquals(listOf(1), crypto.failuresSeenByKdf)
        assertEquals(1, store.stored.failures)
        crypto.passwordCorrect = true
        val ok = assertIs<UnlockInteractor.PasswordResult.Verified>(password().use { unlock.reauthenticate(it) })
        assertTrue(ok.proof.consume())
        assertEquals(0, store.stored.failures)
        assertTrue(crypto.deks.all { dek -> dek.all { it == 0.toByte() } }, "a check-only unlock wipes the DEK")
        assertEquals(SessionState.Locked, session.state.value, "re-authentication does not open anything")
    }

    @Test
    fun reauthenticationIsRefusedDuringALockout() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        repeat(5) { password().use { unlock.unlockWithPassword(it) } }
        val runs = crypto.kdfRuns
        assertIs<UnlockInteractor.PasswordResult.LockedOut>(password().use { unlock.reauthenticate(it) })
        assertEquals(runs, crypto.kdfRuns)
    }

    @Test
    fun reportsLockoutAfterTheFifthWrongPassword() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.passwordCorrect = false
        repeat(4) {
            val r = password().use { unlock.unlockWithPassword(it) }
            assertEquals(0L, (r as UnlockInteractor.PasswordResult.Wrong).lockoutMs)
        }
        val fifth = password().use { unlock.unlockWithPassword(it) }
        assertTrue((fifth as UnlockInteractor.PasswordResult.Wrong).lockoutMs == 30_000L)
    }
}

/** A well-formed keyfile with dummy bytes: the fake crypto never decrypts it. */
internal fun dummyKeyfile() = Keyfile(
    KdfParams.ANDROID_LOW,
    PassSlot(ByteArray(16), Sealed(ByteArray(24), ByteArray(48))),
    RecoverySlot(Sealed(ByteArray(24), ByteArray(48))),
    bio = null,
)

internal class FakeKeyfiles : KeyfileGateway {
    var keyfile: Keyfile? = dummyKeyfile()
    var writes = 0
    var unlockSucceededCalls = 0
    var readError: Exception? = null
    var writeError: Exception? = null
    var unlockSucceededError: Exception? = null

    override fun exists() = keyfile != null

    override fun read(): LoadedKeyfile {
        readError?.let { throw it }
        return LoadedKeyfile(checkNotNull(keyfile), KeyfileSource.MAIN)
    }

    override fun write(keyfile: Keyfile) {
        writeError?.let { throw it }
        this.keyfile = keyfile
        writes++
    }

    override fun onUnlockSucceeded(loaded: LoadedKeyfile) {
        unlockSucceededError?.let { throw it }
        unlockSucceededCalls++
    }
}

/** Stands in for Argon2id + AEAD and records what the attempt store held while the "KDF" ran. */
internal class FakeCrypto(private val store: InMemoryAttemptStore) : KeyCrypto {
    var passwordCorrect = true
    var crashDuringKdf = false
    var kdfRuns = 0
    val failuresSeenByKdf = mutableListOf<Int>()

    /** Runs inside the "KDF", e.g. to lock the session while Argon2id would be running (review finding 3). */
    var duringKdf: () -> Unit = {}

    /** Every DEK handed out, to check that the caller wiped it. */
    val deks = mutableListOf<ByteArray>()

    /** Builds the pending setup of [create]; JVM tests have no libsodium, so they pass a fake (test fixture). */
    var created: (() -> KeyfileService.Created)? = null
    var creates = 0

    private fun kdf() {
        kdfRuns++
        failuresSeenByKdf += store.stored.failures
        duringKdf()
        check(!crashDuringKdf) { "process killed" }
        if (!passwordCorrect) throw CryptoException.WrongPassword()
    }

    override fun unlockWithPassword(keyfile: Keyfile, password: Password): ByteArray {
        kdf()
        return ByteArray(32) { 1 }.also { deks += it }
    }

    override fun changePassword(
        keyfile: Keyfile,
        oldPassword: Password,
        newPassword: Password,
    ): KeyfileService.Rewrapped {
        kdf()
        return KeyfileService.Rewrapped(dummyKeyfile(), fakePassCopy(), null)
    }

    override fun unlockWithRecoveryKey(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray = error("unused")

    override fun resetPassword(
        keyfile: Keyfile,
        recoveryKey: RecoveryKey,
        newPassword: Password,
    ): KeyfileService.Rewrapped = error("unused")

    override fun create(password: Password, params: KdfParams): KeyfileService.Created {
        creates++
        duringKdf()
        return checkNotNull(created) { "set FakeCrypto.created" }()
    }

    override fun setBio(keyfile: Keyfile, bio: BioSlot?): Keyfile = keyfile.withBio(bio)

    override fun calibrate(): KdfParams = KdfParams.ANDROID_LOW
}

/** A KEK_pass copy for fakes: fixed bytes, no libsodium on the JVM (test fixture). */
// TEST FIXTURE ONLY — not a real secret
internal fun fakePassCopy() = PassKekCopy(ByteArray(32) { 2 }, ByteArray(16) { 3 }, KdfParams.ANDROID_LOW)
