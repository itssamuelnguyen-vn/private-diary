package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.secretEquals
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * First-time setup (SPEC 4.1). The new keyfile, the DEK and the recovery key stay in RAM only (here, not in a
 * ViewModel or saved state) until the user has confirmed 2 groups; only then is keyfile.json written. If the
 * process dies before that, nothing is on disk and onboarding starts over.
 *
 * Review finding 7: every lock event (screen off, background timeout, see [SessionManager.lock]) and the app going to
 * the background ([hideKey]) hide the recovery key. It is shown again only after the password just created is typed
 * again, checked through [PasswordGate] (counted, SPEC 4.2). The key itself is kept: no new key is created.
 */
class OnboardingInteractor(
    private val keyfiles: KeyfileGateway,
    private val crypto: KeyCrypto,
    private val session: SessionManager,
    private val gate: PasswordGate,
    private val database: DiaryDatabaseFile,
    private val kekCopies: KekCopyKeeper,
    private val kdfDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val randomBytes: (Int) -> ByteArray = { Sodium.primitives.randomBytes(it) },
    private val constantTimeEquals: (ByteArray, ByteArray) -> Boolean = { a, b -> secretEquals(a, b) },
) {
    @Volatile
    private var pending: KeyfileService.Created? = null
    private var confirmIndices: Pair<Int, Int>? = null
    private var biometricGrant: Reauthenticated? = null
    private val hidden = MutableStateFlow(false)

    /** True while the recovery key must not be drawn. */
    val keyHidden: StateFlow<Boolean> = hidden.asStateFlow()

    val hasPendingSetup: Boolean get() = pending != null

    /**
     * The user chose "Khôi phục từ backup" (intro or key-missing screen, decisions E/F of the 4b plan): after the
     * setup the restore screen opens instead of the empty diary. In memory only: after a process death the user finds
     * the restore under Settings → Backup & khôi phục.
     */
    @Volatile
    var restoreAfterSetup: Boolean = false

    init {
        session.addLockListener(::hideKey)
    }

    /** Measures Argon2id on this device (SPEC 6.1), then creates the DEK, recovery key and both slots. */
    suspend fun prepare(password: Password) {
        val generation = session.lockGeneration()
        val created = withContext(kdfDispatcher) { crypto.create(password, crypto.calibrate()) }
        discard()
        pending = created
        confirmIndices = RecoveryConfirmation.pickTwoGroups(randomBytes)
        // A lock event while the keys were being created: the key starts hidden.
        hidden.value = session.lockGeneration() != generation
    }

    /** Hides the recovery key until [reveal] succeeds. */
    fun hideKey() {
        if (pending != null) hidden.value = true
    }

    /**
     * Shows the recovery key again if [password] is the one just created. Counted like the lock screen; the DEK
     * unwrapped for the check is wiped at once.
     */
    suspend fun reveal(password: Password): UnlockInteractor.PasswordResult {
        val keyfile = checkNotNull(pending).keyfile
        return when (val r = gate.run { crypto.unlockWithPassword(keyfile, password).wipe() }) {
            is PasswordGate.Outcome.Ok -> {
                hidden.value = false
                UnlockInteractor.PasswordResult.Success
            }
            is PasswordGate.Outcome.Wrong -> UnlockInteractor.PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> UnlockInteractor.PasswordResult.LockedOut(r.remainingMs)
        }
    }

    /** The 14 groups to display (SPEC 6.2). Strings, because they are drawn on screen (accepted limit, SPEC 6.6). */
    fun recoveryGroups(): List<String> = checkNotNull(pending).recoveryKey.groups()

    fun confirmationIndices(): Pair<Int, Int> = checkNotNull(confirmIndices)

    /** On success writes keyfile.json and opens the session with the DEK. */
    fun confirm(typedFirst: String, typedSecond: String): Boolean {
        val generation = session.lockGeneration()
        val created = checkNotNull(pending)
        val (i, j) = confirmationIndices()
        val groups = created.recoveryKey.groups()
        val ok = RecoveryConfirmation.matches(groups[i], typedFirst, constantTimeEquals) and
            RecoveryConfirmation.matches(groups[j], typedSecond, constantTimeEquals)
        if (!ok) return false
        keyfiles.create(created.keyfile)
        created.recoveryKey.close()
        pending = null
        confirmIndices = null
        hidden.value = false
        if (session.open(created.dek, generation)) {
            // Step 5 may enable the fingerprint without a second password: it was set seconds ago (finding 2).
            biometricGrant = Reauthenticated()
            try {
                createDatabase()
            } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only (review 4b-2 #5c)
                created.passKek.close()
                created.recoveryKek.wipe()
                throw t
            }
            // SPEC 7.3: the copies for backups, kept in the new database (in the background; they own the keys now).
            kekCopies.keepPass(created.passKek)
            kekCopies.keepRecovery(created.recoveryKek)
        } else {
            created.passKek.close()
            created.recoveryKek.wipe()
        }
        return true
    }

    /**
     * SPEC 4.1 / 6.2: the database is created right after the keyfile, so a keyfile without a database means the
     * data was lost. If the app locks in between (screen off), it is not created: the next unlock then reports
     * "diary data not found" and offers an empty one (accepted false alarm, nothing is lost).
     */
    private fun createDatabase() {
        try {
            database.createEmpty()
        } catch (expected: SessionLockedException) {
            // Locked meanwhile: see above.
        }
    }

    /** The one-time proof for onboarding step 5, or null. */
    fun takeBiometricGrant(): Reauthenticated? = biometricGrant.also { biometricGrant = null }

    fun discard() {
        pending?.let {
            it.dek.wipe()
            it.recoveryKey.close()
            it.passKek.close()
            it.recoveryKek.wipe()
        }
        pending = null
        confirmIndices = null
        hidden.value = false
    }
}
