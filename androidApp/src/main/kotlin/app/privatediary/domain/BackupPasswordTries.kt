package app.privatediary.domain

import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.crypto.CryptoException
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Opening a backup file with a typed secret (SPEC 7.4, 7.5). A password try on a file that carries the keyfile's own
 * salt is a try of the app password, so it counts like the lock screen (SPEC 4.2, review 4b-2 #6): refused during a
 * lockout, and a success resets the count. Other files (a separate backup password, an older password) and recovery
 * keys are not counted: they are not the app's current lock, and anyone with the file can try them outside the app.
 */
class BackupPasswordTries(
    private val documents: BackupDocuments,
    private val keyfiles: KeyfileGateway,
    private val gate: PasswordGate,
    private val io: CoroutineDispatcher,
) {
    sealed interface Attempt<out T> {
        class Ok<T>(val value: T) : Attempt<T>

        data object Wrong : Attempt<Nothing>

        data class LockedOut(val remainingMs: Long) : Attempt<Nothing>
    }

    /**
     * Runs [open] (blocking: it reads [uri]), which throws `BackupException.WrongPassword`/`WrongRecoveryKey` for a
     * wrong secret; any other error is thrown. [salt] reads the password salt from a header. Whatever [open] produced
     * is handed to [discard] if this fails or is cancelled afterwards.
     */
    suspend fun <T : Any> attempt(
        uri: String,
        secret: BackupSecret,
        salt: (InputStream) -> ByteArray,
        discard: (T) -> Unit = {},
        open: () -> T,
    ): Attempt<T> {
        if (secret is BackupSecret.WithPassword && carriesAppSalt(uri, salt)) return counted(discard, open)
        var produced: T? = null
        return try {
            // Assigned inside the block: a cancellation noticed on return still finds it, to discard it.
            withContext(io) { produced = open() }
            Attempt.Ok(checkNotNull(produced))
        } catch (expected: BackupException.WrongPassword) {
            Attempt.Wrong
        } catch (expected: BackupException.WrongRecoveryKey) {
            Attempt.Wrong
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: discard only
            produced?.let(discard)
            throw t
        }
    }

    private suspend fun <T : Any> counted(discard: (T) -> Unit, open: () -> T): Attempt<T> {
        val outcome = gate.run(discard) {
            try {
                open()
            } catch (expected: BackupException.WrongPassword) {
                throw CryptoException.WrongPassword(expected)
            }
        }
        return when (outcome) {
            is PasswordGate.Outcome.Ok -> Attempt.Ok(outcome.value)
            is PasswordGate.Outcome.Wrong ->
                if (outcome.lockoutMs > 0) Attempt.LockedOut(outcome.lockoutMs) else Attempt.Wrong
            is PasswordGate.Outcome.LockedOut -> Attempt.LockedOut(outcome.remainingMs)
        }
    }

    private suspend fun carriesAppSalt(uri: String, salt: (InputStream) -> ByteArray): Boolean = withContext(io) {
        val fileSalt = documents.openInput(uri).use(salt)
        fileSalt.contentEquals(keyfiles.read().keyfile.pass.salt)
    }
}
