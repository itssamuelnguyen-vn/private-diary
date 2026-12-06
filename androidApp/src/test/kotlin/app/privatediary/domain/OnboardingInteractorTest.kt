package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.SecretStreamPulled
import app.privatediary.shared.crypto.SecretStreamState
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * Review finding 7: the recovery key shown during onboarding is hidden on every lock event (screen off, background)
 * and shown again only after the password just created is typed again (counted, SPEC 4.2). No new key is made.
 */
class OnboardingInteractorTest {
    private val store = InMemoryAttemptStore()
    private val attempts = FailedAttempts(store, FakeClock())
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles().apply { keyfile = null }
    private val database = FakeDatabaseFile()
    private val settings = FakeSecureSettings()
    /** The KEK copies handed out by the last [FakeCrypto.create]. */
    private var lastPass: ByteArray? = null
    private var lastRecovery: ByteArray? = null
    private val crypto = FakeCrypto(store).apply {
        created = {
            val pass = fakePassCopy().also { lastPass = it.kek }
            KeyfileService.Created(
                dummyKeyfile(), ByteArray(32) { 3 }, RecoveryKey.generate(FixtureSodium),
                pass, ByteArray(32) { 4 }.also { lastRecovery = it },
            )
        }
    }

    private fun TestScope.onboarding(): OnboardingInteractor {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return OnboardingInteractor(
            keyfiles,
            crypto,
            session,
            PasswordGate(attempts, dispatcher),
            database,
            testKeeper(settings, session, keyfiles, dispatcher),
            dispatcher,
            randomBytes = FixtureSodium::randomBytes,
            constantTimeEquals = { a, b -> a.contentEquals(b) },
        )
    }

    private fun password() = Password.fromChars("y".repeat(12)) // content irrelevant: the fake KDF ignores it

    @Test
    fun aLockEventHidesTheKeyAndOnlyTheNewPasswordShowsItAgain() = runTest {
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        assertFalse(onboarding.keyHidden.value)
        val groups = onboarding.recoveryGroups()

        session.lock() // ACTION_SCREEN_OFF / background timeout go through SessionManager.lock()
        assertTrue(onboarding.keyHidden.value)

        crypto.passwordCorrect = false
        assertIs<UnlockInteractor.PasswordResult.Wrong>(password().use { onboarding.reveal(it) })
        assertTrue(onboarding.keyHidden.value)
        assertEquals(1, store.stored.failures, "a wrong password here counts like on the lock screen")

        crypto.passwordCorrect = true
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { onboarding.reveal(it) })
        assertFalse(onboarding.keyHidden.value)
        assertEquals(groups, onboarding.recoveryGroups(), "the same key comes back")
        assertEquals(1, crypto.creates, "no new key is created")
        assertTrue(crypto.deks.all { dek -> dek.all { it == 0.toByte() } }, "the check-only DEK is wiped")
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun goingToTheBackgroundHidesTheKey() = runTest {
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        onboarding.hideKey() // called by the recovery-key screen on ON_STOP
        assertTrue(onboarding.keyHidden.value)
    }

    @Test
    fun aLockWhileTheKeysAreBeingCreatedStartsHidden() = runTest {
        val onboarding = onboarding()
        crypto.duringKdf = { session.lock() }
        password().use { onboarding.prepare(it) }
        assertTrue(onboarding.keyHidden.value)
    }

    @Test
    fun revealIsRefusedDuringALockout() = runTest {
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        onboarding.hideKey()
        crypto.passwordCorrect = false
        repeat(5) { password().use { onboarding.reveal(it) } }
        val runs = crypto.kdfRuns
        assertIs<UnlockInteractor.PasswordResult.LockedOut>(password().use { onboarding.reveal(it) })
        assertEquals(runs, crypto.kdfRuns)
        assertTrue(onboarding.keyHidden.value)
    }

    @Test
    fun confirmationGrantsExactlyOneFingerprintEnrolment() = runTest {
        // Review finding 2: onboarding step 5 needs no second password (set seconds earlier), but only once.
        val onboarding = onboarding()
        assertNull(onboarding.takeBiometricGrant())
        password().use { onboarding.prepare(it) }
        val groups = onboarding.recoveryGroups()
        val (i, j) = onboarding.confirmationIndices()
        assertTrue(onboarding.confirm(groups[i], groups[j]))
        assertEquals(SessionState.Unlocked, session.state.value)
        assertNotNull(onboarding.takeBiometricGrant())
        assertNull(onboarding.takeBiometricGrant())
    }

    @Test
    fun confirmationCreatesTheEmptyDatabaseRightAfterTheKeyfile() = runTest {
        // SPEC 4.1 / 6.2: a keyfile without a database means "diary data missing" at the next start, so onboarding
        // creates the database at once, in the open session.
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        val groups = onboarding.recoveryGroups()
        val (i, j) = onboarding.confirmationIndices()
        var keyfileWrittenFirst = false
        var sessionOpenFirst = false
        database.onCreate = {
            keyfileWrittenFirst = keyfiles.writes == 1
            sessionOpenFirst = session.state.value == SessionState.Unlocked
        }
        assertFalse(onboarding.confirm("ZZZZ", "ZZZZ"))
        assertEquals(0, database.creates, "a wrong confirmation creates nothing")

        assertTrue(onboarding.confirm(groups[i], groups[j]))
        assertEquals(1, database.creates)
        assertTrue(keyfileWrittenFirst, "the keyfile is written before the database is created")
        assertTrue(sessionOpenFirst, "the database is created with the new session's key")
    }

    @Test
    fun `the confirmation keeps both KEK copies in the new database`() = runTest {
        // SPEC 7.3: backups can run without asking for the password or the recovery key.
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        val groups = onboarding.recoveryGroups()
        val (i, j) = onboarding.confirmationIndices()
        assertTrue(onboarding.confirm(groups[i], groups[j]))
        advanceUntilIdle()
        assertTrue(KekCopyKeeper.PASS_KEY in settings.values)
        assertTrue(KekCopyKeeper.RECOVERY_KEY in settings.values)
    }

    @Test
    fun aLockDuringTheConfirmationCreatesNoDatabase() = runTest {
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        val groups = onboarding.recoveryGroups()
        val (i, j) = onboarding.confirmationIndices()
        database.createError = app.privatediary.security.SessionLockedException()
        // Locked between the session open and the database creation: no crash, the keyfile stays written and the
        // next unlock reports the missing database (accepted false alarm, SPEC 4.1).
        assertTrue(onboarding.confirm(groups[i], groups[j]))
        assertEquals(1, keyfiles.writes)
        assertEquals(0, database.creates)
    }

    @Test
    fun `a database that cannot be created still wipes both KEK copies`() = runTest {
        // Review 4b-2 #5c.
        val onboarding = onboarding()
        password().use { onboarding.prepare(it) }
        val groups = onboarding.recoveryGroups()
        val (i, j) = onboarding.confirmationIndices()
        database.createError = java.io.IOException("test: disk full")
        assertFailsWith<java.io.IOException> { onboarding.confirm(groups[i], groups[j]) }
        assertTrue(checkNotNull(lastPass).all { it == 0.toByte() })
        assertTrue(checkNotNull(lastRecovery).all { it == 0.toByte() })
    }
}

/**
 * Test fixture, NOT cryptography: JVM unit tests cannot load the Android libsodium build, and these tests only need
 * a recovery key object to display. Random bytes are a counter; "BLAKE2b" is a byte copy.
 */
internal object FixtureSodium : SodiumPrimitives {
    private var next = 0

    override fun randomBytes(size: Int) = ByteArray(size) { (next++).toByte() }

    override fun blake2b(outputBytes: Int, input: ByteArray) = ByteArray(outputBytes) { input[it % input.size] }

    override fun memcmp(a: ByteArray, b: ByteArray) = a.contentEquals(b)

    override fun aeadEncrypt(message: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray) = unused()

    override fun aeadDecrypt(ciphertext: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray) = unused()

    override fun argon2id(outputBytes: Int, password: ByteArray, salt: ByteArray, opsLimit: Long, memLimitBytes: Long) =
        unused()

    override fun kdfDerive(outputBytes: Int, subkeyId: Long, context: ByteArray, key: ByteArray) = unused()

    override fun secretStreamInitPush(key: ByteArray, header: ByteArray): SecretStreamState = unused()

    override fun secretStreamPush(state: SecretStreamState, message: ByteArray, ad: ByteArray?, tag: Byte) = unused()

    override fun secretStreamInitPull(header: ByteArray, key: ByteArray): SecretStreamState? = unused()

    override fun secretStreamPull(
        state: SecretStreamState,
        ciphertext: ByteArray,
        ad: ByteArray?,
    ): SecretStreamPulled? = unused()

    override fun boxKeypair(publicKey: ByteArray, secretKey: ByteArray) = unused()

    override fun boxSeal(message: ByteArray, recipientPublicKey: ByteArray): ByteArray? = unused()

    override fun boxSealOpen(ciphertext: ByteArray, publicKey: ByteArray, secretKey: ByteArray): ByteArray? = unused()

    override fun sha256(input: ByteArray) = unused()

    private fun unused(): Nothing = error("not used by these tests")
}
