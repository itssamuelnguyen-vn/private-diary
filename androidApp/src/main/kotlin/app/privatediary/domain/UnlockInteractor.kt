package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.PassKekCopy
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
    private val kekCopies: KekCopyKeeper,
    private val kdfDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val failureWipe: FailureWipe? = null,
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

        /** Wrong once too often, and the user wanted everything deleted then (SPEC 4.2, [FailureWipe]). */
        data object Wiping : PasswordResult
    }

    sealed interface RecoveryResult {
        data object Success : RecoveryResult

        data object WrongKey : RecoveryResult

        /** The new password was set, but the app was locked meanwhile: unlock with the new password. */
        data object Interrupted : RecoveryResult
    }

    suspend fun remainingLockoutMs(): Long = attempts.remainingLockoutMs()

    /** The lock screen's password: the only check that can start [FailureWipe]. */
    suspend fun unlockWithPassword(password: Password): PasswordResult {
        val generation = session.lockGeneration()
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        return when (val r = gate.run(::discardOpened) { crypto.openWithPassword(loaded.keyfile, password) }) {
            is PasswordGate.Outcome.Ok -> {
                val opened = r.value
                opened.discardOnFailure(::discardOpened) {
                    withContext(NonCancellable + kdfDispatcher) { keyfiles.onUnlockSucceeded(loaded) }
                }
                // Review 4b-2 #5d: the copy is closed whatever session.open does.
                val current = opened.passKek.discardOnFailure(PassKekCopy::close) {
                    session.open(opened.dek, generation)
                }
                if (current) {
                    // SPEC 7.3: the copy of KEK_pass is written again only if the kept one is missing or stale.
                    kekCopies.keepPass(opened.passKek, refreshFor = loaded.keyfile)
                    PasswordResult.Success
                } else {
                    opened.passKek.close()
                    PasswordResult.Interrupted
                }
            }
            is PasswordGate.Outcome.Wrong -> {
                val wiping = withContext(NonCancellable) { failureWipe?.afterWrongPassword() == true }
                if (wiping) PasswordResult.Wiping else PasswordResult.Wrong(r.lockoutMs)
            }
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

    /**
     * SPEC 7.3: the app password typed again before every manual backup (review 4b-2 #6). Counted like the lock screen
     * (SPEC 4.2); on success a fresh copy of KEK_pass is stored before this returns, the DEK is wiped, and the result
     * is [PasswordResult.Verified] with the single-use proof the backup needs.
     */
    suspend fun keepPassCopy(password: Password): PasswordResult {
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        return when (val r = gate.run(::discardOpened) { crypto.openWithPassword(loaded.keyfile, password) }) {
            is PasswordGate.Outcome.Ok -> {
                r.value.dek.wipe()
                kekCopies.keepPassNow(r.value.passKek)
                PasswordResult.Verified(Reauthenticated())
            }
            is PasswordGate.Outcome.Wrong -> PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> PasswordResult.LockedOut(r.remainingMs)
        }
    }

    /** SPEC 6.3: recovery key → DEK → a new password is set at once (same submit). */
    suspend fun unlockWithRecoveryKey(recoveryKey: RecoveryKey, newPassword: Password): RecoveryResult {
        val generation = session.lockGeneration()
        var produced: ByteArray? = null
        var reset: KeyfileService.Rewrapped? = null
        val dek = try {
            withContext(kdfDispatcher) {
                val keyfile = keyfiles.read().keyfile
                val dek = try {
                    crypto.unlockWithRecoveryKey(keyfile, recoveryKey)
                } catch (expectedWrongKey: CryptoException.WrongRecoveryKey) {
                    return@withContext null // reported to the user as "wrong recovery key"
                }
                produced = dek
                reset = crypto.resetPassword(keyfile, recoveryKey, newPassword)
                keyfiles.write(checkNotNull(reset).keyfile)
                dek
            } ?: return RecoveryResult.WrongKey
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: cleanup only (finding 10)
            produced?.wipe()
            reset?.close()
            throw t
        }
        // The keyfile is already written: a counter that cannot be reset must not undo the unlock (finding 9).
        resetCounterAfterSuccess(attempts)
        val copies = checkNotNull(reset)
        return if (session.open(dek, generation)) {
            // SPEC 7.3: both copies are new (new password; the recovery key was just typed).
            kekCopies.keepPass(copies.passKek)
            copies.recoveryKek?.let(kekCopies::keepRecovery)
            RecoveryResult.Success
        } else {
            copies.close()
            RecoveryResult.Interrupted
        }
    }

    /** SPEC 6.3: needs the old password, which counts like the lock screen (SPEC 4.2). */
    suspend fun changePassword(oldPassword: Password, newPassword: Password): PasswordResult {
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        val changed = gate.run(KeyfileService.Rewrapped::close) {
            crypto.changePassword(loaded.keyfile, oldPassword, newPassword)
        }
        return when (val r = changed) {
            is PasswordGate.Outcome.Ok -> {
                val rewrapped = r.value
                rewrapped.discardOnFailure(KeyfileService.Rewrapped::close) {
                    withContext(NonCancellable + kdfDispatcher) { keyfiles.write(rewrapped.keyfile) }
                }
                // SPEC 7.3: the copy of the new KEK_pass; old backups keep opening with the old password.
                kekCopies.keepPass(rewrapped.passKek)
                PasswordResult.Success
            }
            is PasswordGate.Outcome.Wrong -> PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> PasswordResult.LockedOut(r.remainingMs)
        }
    }
}

/** A password unlock that is not used: the DEK and the copy of KEK_pass are wiped. */
private fun discardOpened(opened: KeyfileService.Opened) {
    opened.dek.wipe()
    opened.passKek.close()
}
