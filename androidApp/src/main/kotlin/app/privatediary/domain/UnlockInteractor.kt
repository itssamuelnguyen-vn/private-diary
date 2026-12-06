package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Unlock flows of SPEC 6.3 with the attempt limit of SPEC 4.2.
 *
 * Password (lock screen, old password of "change password", re-authentication before enabling the fingerprint):
 * read keyfile → [PasswordGate] (refuses while locked out, otherwise counts and SAVES the attempt) → Argon2id → on
 * success reset the count. Recovery key: not counted and allowed during a lockout (256-bit key, typos caught before
 * any KDF).
 *
 * Every unlock captures [SessionManager.lockGeneration] before the KDF: if the app was locked meanwhile (screen off
 * during Argon2id, review finding 3), the DEK is wiped and the app stays locked ([PasswordResult.Interrupted]).
 */
class UnlockInteractor(
    private val keyfiles: KeyfileGateway,
    private val crypto: KeyCrypto,
    private val attempts: FailedAttempts,
    private val session: SessionManager,
    private val kdfDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val gate = PasswordGate(attempts, kdfDispatcher)

    sealed interface PasswordResult {
        data object Success : PasswordResult

        /** Re-authentication succeeded; [proof] allows one new credential (the fingerprint slot). */
        class Verified(val proof: Reauthenticated) : PasswordResult

        /** The password was right, but the app was locked while Argon2id ran: it stays locked. */
        data object Interrupted : PasswordResult

        /** Wrong password; [lockoutMs] > 0 when this failure started a lockout. */
        data class Wrong(val lockoutMs: Long) : PasswordResult

        data class LockedOut(val remainingMs: Long) : PasswordResult
    }

    sealed interface RecoveryResult {
        data object Success : RecoveryResult

        data object WrongKey : RecoveryResult

        /** The new password was set, but the app was locked meanwhile: unlock with the new password. */
        data object Interrupted : RecoveryResult
    }

    suspend fun remainingLockoutMs(): Long = attempts.remainingLockoutMs()

    suspend fun unlockWithPassword(password: Password): PasswordResult {
        val generation = session.lockGeneration()
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        return when (val r = gate.run(ByteArray::wipe) { crypto.unlockWithPassword(loaded.keyfile, password) }) {
            is PasswordGate.Outcome.Ok -> {
                val dek = r.value
                dek.discardOnFailure(ByteArray::wipe) {
                    withContext(NonCancellable + kdfDispatcher) { keyfiles.onUnlockSucceeded(loaded) }
                }
                if (session.open(dek, generation)) PasswordResult.Success else PasswordResult.Interrupted
            }
            is PasswordGate.Outcome.Wrong -> PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> PasswordResult.LockedOut(r.remainingMs)
        }
    }

    /**
     * Checks the current password without opening anything (review finding 2): counted like the lock screen, and the
     * derived DEK is wiped at once. On success returns a single-use [Reauthenticated] proof.
     */
    suspend fun reauthenticate(password: Password): PasswordResult {
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        return when (val r = gate.run { crypto.unlockWithPassword(loaded.keyfile, password).wipe() }) {
            is PasswordGate.Outcome.Ok -> PasswordResult.Verified(Reauthenticated())
            is PasswordGate.Outcome.Wrong -> PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> PasswordResult.LockedOut(r.remainingMs)
        }
    }

    /** SPEC 6.3: recovery key → DEK → a new password is set at once (same submit). */
    suspend fun unlockWithRecoveryKey(recoveryKey: RecoveryKey, newPassword: Password): RecoveryResult {
        val generation = session.lockGeneration()
        var produced: ByteArray? = null
        val dek = try {
            withContext(kdfDispatcher) {
                val keyfile = keyfiles.read().keyfile
                val dek = try {
                    crypto.unlockWithRecoveryKey(keyfile, recoveryKey)
                } catch (expectedWrongKey: CryptoException.WrongRecoveryKey) {
                    return@withContext null // reported to the user as "wrong recovery key"
                }
                produced = dek
                crypto.resetPassword(keyfile, recoveryKey, newPassword).use { keyfiles.write(it.keyfile) }
                dek
            } ?: return RecoveryResult.WrongKey
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: cleanup only (finding 10)
            produced?.wipe()
            throw t
        }
        // The keyfile is already written: a counter that cannot be reset must not undo the unlock (finding 9).
        resetCounterAfterSuccess(attempts)
        return if (session.open(dek, generation)) RecoveryResult.Success else RecoveryResult.Interrupted
    }

    /** SPEC 6.3: needs the old password, which counts like the lock screen (SPEC 4.2). */
    suspend fun changePassword(oldPassword: Password, newPassword: Password): PasswordResult {
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        val changed = gate.run(KeyfileService.Rewrapped::close) {
            crypto.changePassword(loaded.keyfile, oldPassword, newPassword)
        }
        return when (val r = changed) {
            is PasswordGate.Outcome.Ok -> {
                r.value.use { rewrapped ->
                    withContext(NonCancellable + kdfDispatcher) { keyfiles.write(rewrapped.keyfile) }
                }
                PasswordResult.Success
            }
            is PasswordGate.Outcome.Wrong -> PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> PasswordResult.LockedOut(r.remainingMs)
        }
    }
}
