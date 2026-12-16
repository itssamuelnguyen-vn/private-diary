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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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

    private val settings = FakeSecureSettings()

    private fun interactor(dispatcher: TestDispatcher) = UnlockInteractor(
        keyfiles, crypto, attempts, session, testKeeper(settings, session, keyfiles, dispatcher), dispatcher,
    )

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

    /** SPEC 4.2: every place a password is typed, [times] wrong ones, the lockouts waited out. */
    private suspend fun wrong(times: Int, type: suspend (Password) -> UnlockInteractor.PasswordResult) {
        crypto.passwordCorrect = false
        repeat(times) {
            clock.elapsedMs += 3_600_000
            password().use { type(it) }
        }
    }

    private fun wiping(dispatcher: TestDispatcher, on: Boolean, wipes: MutableList<Int>) = UnlockInteractor(
        keyfiles, crypto, attempts, session, testKeeper(settings, session, keyfiles, dispatcher), dispatcher,
        FailureWipe({ on }, attempts::failures) { wipes += store.stored.failures },
    )

    @Test
    fun `the 20th wrong password on the lock screen deletes everything, not the 19th`() = runTest {
        val wipes = mutableListOf<Int>()
        val unlock = wiping(StandardTestDispatcher(testScheduler), on = true, wipes)
        wrong(19) { unlock.unlockWithPassword(it) }
        assertEquals(emptyList(), wipes)
        clock.elapsedMs += 3_600_000
        assertIs<UnlockInteractor.PasswordResult.Wiping>(password().use { unlock.unlockWithPassword(it) })
        assertEquals(listOf(20), wipes)
    }

    @Test
    fun `off, which is the default, nothing is ever deleted`() = runTest {
        val wipes = mutableListOf<Int>()
        val unlock = wiping(StandardTestDispatcher(testScheduler), on = false, wipes)
        wrong(30) { unlock.unlockWithPassword(it) }
        assertEquals(30, store.stored.failures)
        assertEquals(emptyList(), wipes)
    }

    @Test
    fun `wrong passwords typed in Settings count but delete nothing, the next one on the lock screen does`() = runTest {
        val wipes = mutableListOf<Int>()
        val unlock = wiping(StandardTestDispatcher(testScheduler), on = true, wipes)
        wrong(10) { unlock.reauthenticate(it) }
        wrong(10) { old -> password().use { unlock.changePassword(old, it) } }
        wrong(5) { unlock.keepPassCopy(it) }
        assertEquals(25, store.stored.failures)
        assertEquals(emptyList(), wipes, "a password dialog in the app deleted the diary")
        wrong(1) { unlock.unlockWithPassword(it) }
        assertEquals(listOf(26), wipes)
    }

    @Test
    fun `the right password, a lockout or a killed check deletes nothing after 20 failures`() = runTest {
        val wipes = mutableListOf<Int>()
        val unlock = wiping(StandardTestDispatcher(testScheduler), on = true, wipes)
        wrong(20) { unlock.reauthenticate(it) }
        assertIs<UnlockInteractor.PasswordResult.LockedOut>(password().use { unlock.unlockWithPassword(it) })
        clock.elapsedMs += 3_600_000
        crypto.crashDuringKdf = true
        assertFailsWith<IllegalStateException> { password().use { unlock.unlockWithPassword(it) } }
        crypto.crashDuringKdf = false
        clock.elapsedMs += 3_600_000
        crypto.passwordCorrect = true
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { unlock.unlockWithPassword(it) })
        assertEquals(emptyList(), wipes)
        assertEquals(0, store.stored.failures)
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
    fun `a password unlock keeps the copy of KEK_pass for backups`() = runTest {
        // SPEC 7.3: sealed with the DEK in settings_secure, written only when missing or stale.
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { unlock.unlockWithPassword(it) })
        advanceUntilIdle()
        assertTrue(KekCopyKeeper.PASS_KEY in settings.values)
        assertTrue(crypto.passCopies.single().let { c -> runCatching { c.kek }.isFailure }, "handed over, then closed")
    }

    @Test
    fun `a password unlock interrupted by a lock keeps no copy and wipes it`() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        crypto.duringKdf = { session.lock() }
        assertIs<UnlockInteractor.PasswordResult.Interrupted>(password().use { unlock.unlockWithPassword(it) })
        advanceUntilIdle()
        assertTrue(settings.values.isEmpty())
        assertTrue(runCatching { crypto.passCopies.single().kek }.isFailure, "closed")
    }

    @Test
    fun `a password change keeps the copy of the new KEK_pass`() = runTest {
        val unlock = interactor(StandardTestDispatcher(testScheduler))
        check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
        assertIs<UnlockInteractor.PasswordResult.Success>(
            password().use { old -> password().use { new -> unlock.changePassword(old, new) } },
        )
        advanceUntilIdle()
        assertTrue(KekCopyKeeper.PASS_KEY in settings.values)
    }

    @Test
    fun `the app password typed for a backup keeps a fresh KEK_pass copy and counts like the lock screen`() =
        runTest {
            val unlock = interactor(StandardTestDispatcher(testScheduler))
            check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
            crypto.passwordCorrect = false
            assertIs<UnlockInteractor.PasswordResult.Wrong>(password().use { unlock.keepPassCopy(it) })
            assertEquals(1, store.stored.failures)
            assertTrue(settings.values.isEmpty())
            crypto.passwordCorrect = true
            val ok = assertIs<UnlockInteractor.PasswordResult.Verified>(password().use { unlock.keepPassCopy(it) })
            assertTrue(ok.proof.consume(), "a single-use proof for the backup (review 4b-2 #6)")
            assertTrue(KekCopyKeeper.PASS_KEY in settings.values, "stored before it returns")
            assertTrue(crypto.deks.last().all { it == 0.toByte() }, "the DEK is wiped")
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

    /** Thrown once the new file is in place. */
    var writeErrorAfter: Exception? = null
    var unlockSucceededError: Exception? = null

    override fun exists() = keyfile != null

    override fun read(): LoadedKeyfile {
        readError?.let { throw it }
        return LoadedKeyfile(checkNotNull(keyfile), KeyfileSource.MAIN)
    }

    override fun create(keyfile: Keyfile) = write(keyfile)

    override fun write(keyfile: Keyfile) {
        writeError?.let { throw it }
        this.keyfile = keyfile
        writes++
        writeErrorAfter?.let { throw it }
    }

    override fun onUnlockSucceeded(loaded: LoadedKeyfile) {
        unlockSucceededError?.let { throw it }
        unlockSucceededCalls++
    }

    var deleteError: Exception? = null

    override fun delete() {
        deleteError?.let { throw it }
        keyfile = null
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

    /** Every KEK_pass copy handed out, to check that the caller kept or closed it. */
    val passCopies = mutableListOf<PassKekCopy>()

    override fun openWithPassword(keyfile: Keyfile, password: Password): KeyfileService.Opened {
        val dek = unlockWithPassword(keyfile, password)
        return KeyfileService.Opened(dek, fakePassCopy().also { passCopies += it })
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

    /** Builds the result of [rotateRecoveryKey] (test fixture). */
    var rotated: (() -> KeyfileService.RotatedRecovery)? = null

    override fun rotateRecoveryKey(keyfile: Keyfile, password: Password): KeyfileService.RotatedRecovery {
        kdf()
        return checkNotNull(rotated) { "set FakeCrypto.rotated" }()
    }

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

/** A [KekCopyKeeper] over fakes, running on [dispatcher] (test fixture). */
internal fun testKeeper(
    settings: FakeSecureSettings,
    session: SessionManager,
    keyfiles: KeyfileGateway,
    dispatcher: TestDispatcher,
    sealing: FakeKekSealing = FakeKekSealing(),
) = KekCopyKeeper(settings, sealing, session, keyfiles, CoroutineScope(dispatcher), dispatcher)
