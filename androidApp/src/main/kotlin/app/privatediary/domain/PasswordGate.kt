package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The SPEC 4.2 order for every password check (lock screen, old password of "change password", re-authentication
 * before enabling the fingerprint, showing the recovery key again during onboarding): refuse while locked out,
 * otherwise count and SAVE the attempt, then run the KDF (Argon2id); reset the count only if it succeeded.
 *
 * Whatever the KDF produced is handed to [discard] (wipe) if anything after it fails or the caller is cancelled
 * (review finding 10): a derived DEK is never left in memory unwiped.
 */
class PasswordGate(private val attempts: FailedAttempts, private val kdfDispatcher: CoroutineDispatcher) {
    sealed interface Outcome<out T> {
        class Ok<T>(val value: T) : Outcome<T>

        class Wrong(val lockoutMs: Long) : Outcome<Nothing>

        class LockedOut(val remainingMs: Long) : Outcome<Nothing>
    }

    suspend fun <T : Any> run(discard: (T) -> Unit = {}, kdf: () -> T): Outcome<T> {
        val gate = attempts.beforeAttempt()
        return if (gate is FailedAttempts.Gate.LockedOut) Outcome.LockedOut(gate.remainingMs) else counted(discard, kdf)
    }

    /** The attempt is already counted and saved: run the KDF. */
    private suspend fun <T : Any> counted(discard: (T) -> Unit, kdf: () -> T): Outcome<T> {
        val value = runKdf(discard, kdf)
            ?: return Outcome.Wrong(withContext(NonCancellable) { attempts.remainingLockoutMs() })
        value.discardOnFailure(discard) { resetCounterAfterSuccess(attempts) }
        return Outcome.Ok(value)
    }

    /** The KDF result, or null for a wrong password (not swallowed: reported as "wrong password", still counted). */
    private suspend fun <T : Any> runKdf(discard: (T) -> Unit, kdf: () -> T): T? {
        var produced: T? = null
        try {
            withContext(kdfDispatcher) { produced = kdf() }
        } catch (expectedWrongPassword: CryptoException.WrongPassword) {
            return null
        } catch (e: CancellationException) {
            // The KDF may have finished just before the cancellation was noticed.
            produced?.let(discard)
            throw e
        }
        return checkNotNull(produced)
    }
}

/**
 * Resets the count after a successful unlock. If the attempt store cannot be written (review finding 9), the unlock
 * still goes ahead: the count stays as it was, which errs on the side of an earlier lockout, never a later one.
 */
suspend fun resetCounterAfterSuccess(attempts: FailedAttempts) {
    try {
        withContext(NonCancellable) { attempts.onSuccess() }
    } catch (expectedStoreFailure: IOException) {
        // Fails closed (see above); the store's own corruption handler also fails closed.
    }
}

/** Runs [block]; if it throws (or is cancelled), hands this value to [discard] first. */
inline fun <T, R> T.discardOnFailure(discard: (T) -> Unit, block: () -> R): R = try {
    block()
} catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: cleanup only
    discard(this)
    throw t
}
