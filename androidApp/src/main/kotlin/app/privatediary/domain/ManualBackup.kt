package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * A manual backup (SPEC 7.3) into the document the user picked (`ACTION_CREATE_DOCUMENT`). Before every backup the
 * app password is typed again (counted, SPEC 4.2; review 4b-2 #6): [run] needs that [Reauthenticated] proof. The
 * backup key is wrapped with the kept KEKs ([KekCopyKeeper], so the app password and the recovery key both open it),
 * or with a separate backup password and the recovery key.
 *
 * Irreversible and long, so it must stay safe when the app locks or is killed half-way (lesson of the desktop pending
 * destructions):
 * - As soon as the document is picked, a marker (its URI and display name, no content) is kept in settings_secure
 *   ([claim]) and the app keeps a persistable permission on it, so even after the process is killed the app can
 *   still delete it ([takeInterrupted], review 4b-2 #2).
 * - The file is written, then decrypted again IN FULL from the document itself; only then are the marker and the
 *   permission dropped.
 * - The streams check the session at every read and write: a lock (or the screen going away) stops the work at once,
 *   with no key or plaintext processed after it (review 4b-2 #3).
 * - Every failure, a lock and a cancellation delete the document; a document already gone counts as deleted (review
 *   4b-2 #1). The marker is dropped whenever the database still allows it, and only if it is still this document's
 *   (review 4b-2 #9); otherwise the next unlock reports it. Every report names the file.
 */
class ManualBackup(
    private val keeper: KekCopyKeeper,
    private val engine: BackupEngine,
    private val documents: BackupDocuments,
    private val settings: SecureSettingsStore,
    private val keyfiles: KeyfileGateway,
    private val session: SessionManager,
    private val io: CoroutineDispatcher,
) {
    sealed interface Result {
        /** Written and checked in full. */
        class Done(val summary: BackupSummary) : Result

        /** A KEK copy is missing or stale ([missing]); the document was deleted unless [deleted] is false. */
        data class NeedsKeys(val missing: BackupKeks.Missing, val deleted: Boolean) : Result

        /** The app locked: the document was deleted (else the next unlock reports it). */
        data class Interrupted(val name: String?, val deleted: Boolean) : Result

        /** Could not be written or did not verify; the document was deleted unless [deleted] is false. */
        data class Failed(val name: String?, val deleted: Boolean) : Result
    }

    /** A backup that did not finish earlier (killed or locked), reported once. */
    data class Interrupted(val name: String?, val deleted: Boolean)

    /**
     * The user picked [uri]: the marker (with the name the provider shows) is set and a persistable permission kept
     * before anything else, so the empty document the picker created is never left behind unknown. Returns the name.
     */
    suspend fun claim(uri: String): String? {
        val name = withContext(io) {
            documents.keep(uri)
            documents.displayName(uri)
        }
        settings.put(PENDING_KEY, uri)
        if (name != null) settings.put(PENDING_NAME_KEY, name) else settings.remove(PENDING_NAME_KEY)
        return name
    }

    /**
     * The user gave up after picking [uri], or the screen failed: its document is deleted (true when gone) and the
     * marker removed if the app is still unlocked (else the next unlock reports it). Never throws.
     */
    suspend fun abandon(uri: String): Boolean = abandonAfter(uri)

    /** What must still be typed, after the app password was typed again (null: the kept KEKs are ready). */
    suspend fun keysNeeded(): BackupKeks.Missing? = when (val keks = keeper.forBackup()) {
        is BackupKeks.Ready -> null.also { keks.close() }
        is BackupKeks.Missing -> keks
    }

    /** Whether a backup was left unfinished earlier (shown on the settings page; [takeInterrupted] handles it). */
    suspend fun hasInterrupted(): Boolean = settings.get(PENDING_KEY) != null

    /** A backup left unfinished earlier, if any: its document is deleted now if still there, then forgotten. */
    suspend fun takeInterrupted(): Interrupted? {
        val uri = settings.get(PENDING_KEY) ?: return null
        val name = settings.get(PENDING_NAME_KEY)
        val deleted = delete(uri)
        clearMarker(uri) // reported now, whatever the delete did
        return Interrupted(name, deleted)
    }

    /**
     * Backs the diary up into [uri], which [claim] has marked. [proof]: the app password was just typed again; it is
     * spent here (throws [IllegalArgumentException] if missing or spent). With [separatePassword], that password and
     * the recovery key open the backup.
     */
    suspend fun run(uri: String, proof: Reauthenticated?, separatePassword: Password? = null): Result {
        require(proof != null && proof.consume()) { "A manual backup needs the app password typed again" }
        val name = settings.get(PENDING_NAME_KEY)
        return try {
            when (val keks = keeper.forBackup()) {
                is BackupKeks.Ready -> keks.use { backUp(uri, it, separatePassword) }
                is BackupKeks.Missing -> Result.NeedsKeys(keks, abandonAfter(uri))
            }
        } catch (e: CancellationException) {
            abandonAfter(uri)
            throw e
        } catch (expected: SessionLockedException) {
            Result.Interrupted(name, abandonAfter(uri))
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the operation (BackupException, IOException, database and provider errors): reported.
            Result.Failed(name, abandonAfter(uri))
        }
    }

    private suspend fun backUp(uri: String, keks: BackupKeks.Ready, separatePassword: Password?): Result {
        val guard = SessionGuard(session, currentCoroutineContext()[Job])
        var separate: PassKekCopy? = null
        try {
            if (separatePassword != null) {
                val params = withContext(io) { keyfiles.read().keyfile.kdf }
                // Assigned inside the block: a cancellation noticed on return still finds it, to wipe it.
                withContext(io) { separate = engine.passKekFor(separatePassword, params) }
            }
            val pass = separate ?: keks.pass
            val summary = withContext(io) {
                val keys = BackupWrapKeys.FromKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedOutput(documents.openOutput(uri), guard).use { engine.write(it, keys) }
                val check = BackupSecret.WithKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedInput(documents.openInput(uri), guard).use { engine.verify(it, check) }
            }
            guard.check()
            clearMarker(uri)
            withContext(io) { documents.release(uri) }
            return Result.Done(summary)
        } finally {
            separate?.close()
        }
    }

    /** Deletes [uri] (true when it is gone) and drops the marker if the database still allows it. */
    private suspend fun abandonAfter(uri: String): Boolean = withContext(NonCancellable) {
        val deleted = delete(uri)
        try {
            clearMarker(uri)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked (SessionLockedException) or a database error: the marker stays and the next unlock reports this
            // backup ([takeInterrupted]). Boundary of a cleanup that must not hide the original outcome.
        }
        deleted
    }

    private suspend fun delete(uri: String): Boolean = withContext(NonCancellable + io) {
        val result = documents.delete(uri)
        if (result != DeleteResult.FAILED) documents.release(uri)
        result != DeleteResult.FAILED
    }

    /** Drops the marker only if it still names [uri] (a later backup may have set its own, review 4b-2 #9). */
    private suspend fun clearMarker(uri: String) {
        if (settings.get(PENDING_KEY) == uri) {
            settings.remove(PENDING_KEY)
            settings.remove(PENDING_NAME_KEY)
        }
    }

    companion object {
        /** settings_secure: the URI of the backup being written (SPEC 7.3); never any content. */
        const val PENDING_KEY = "manual_backup_pending"

        /** settings_secure: its display name, so every report names the file. */
        const val PENDING_NAME_KEY = "manual_backup_pending_name"
    }
}

/**
 * "Kiểm tra file backup" (SPEC 7.4): decrypts and checks the whole file; writes nothing anywhere. A password try on a
 * file that carries the keyfile's own salt is a try of the app password and counts like the lock screen (review
 * 4b-2 #6, SPEC 4.2); other files (separate backup passwords, older passwords) are not counted.
 */
class VerifyBackup(
    private val engine: BackupEngine,
    private val documents: BackupDocuments,
    private val keyfiles: KeyfileGateway,
    private val gate: PasswordGate,
    private val io: CoroutineDispatcher,
) {
    sealed interface Result {
        class Ok(val summary: BackupSummary) : Result

        data object WrongSecret : Result

        /** Too many wrong tries of the app password ([remainingMs] left), SPEC 4.2. */
        data class LockedOut(val remainingMs: Long) : Result

        data object NewerVersion : Result

        /** Not a backup of this app, cut short, or changed. */
        data object Damaged : Result

        /** The document could not be read. */
        data object Unreadable : Result
    }

    /** The caller keeps (and closes) [secret]'s password or recovery key. */
    suspend fun check(uri: String, secret: BackupSecret): Result = mapErrors {
        if (secret is BackupSecret.WithPassword && carriesAppSalt(uri)) {
            counted(uri, secret)
        } else {
            Result.Ok(withContext(io) { plain(uri, secret) })
        }
    }

    private suspend fun counted(uri: String, secret: BackupSecret): Result {
        val outcome = gate.run {
            try {
                plain(uri, secret)
            } catch (expected: BackupException.WrongPassword) {
                throw CryptoException.WrongPassword(expected)
            }
        }
        return when (outcome) {
            is PasswordGate.Outcome.Ok -> Result.Ok(outcome.value)
            is PasswordGate.Outcome.Wrong ->
                if (outcome.lockoutMs > 0) Result.LockedOut(outcome.lockoutMs) else Result.WrongSecret
            is PasswordGate.Outcome.LockedOut -> Result.LockedOut(outcome.remainingMs)
        }
    }

    private suspend fun carriesAppSalt(uri: String): Boolean = withContext(io) {
        val salt = documents.openInput(uri).use { engine.passwordSalt(it) }
        salt.contentEquals(keyfiles.read().keyfile.pass.salt)
    }

    private fun plain(uri: String, secret: BackupSecret): BackupSummary =
        documents.openInput(uri).use { engine.verify(it, secret) }

    private suspend fun mapErrors(block: suspend () -> Result): Result = try {
        block()
    } catch (expected: BackupException) {
        when (expected) {
            is BackupException.WrongPassword, is BackupException.WrongRecoveryKey -> Result.WrongSecret
            is BackupException.NewerVersion -> Result.NewerVersion
            else -> Result.Damaged
        }
    } catch (expected: IOException) {
        Result.Unreadable
    } catch (expected: SecurityException) {
        Result.Unreadable
    }
}

/** How [BackupDocuments.delete] ended (review 4b-2 #1): a document already gone counts as deleted. */
enum class DeleteResult { DELETED, GONE, FAILED }

/**
 * Stops a backup at once when the app locks (the lock generation changes) or the coroutine is cancelled (review 4b-2
 * #3): checked at every read and write of the document, so nothing is written, read or decrypted after it.
 */
private class SessionGuard(private val session: SessionManager, private val job: Job?) {
    private val generation = session.lockGeneration()

    fun check() {
        if (job != null && !job.isActive) throw CancellationException("The backup was cancelled")
        if (session.lockGeneration() != generation || session.state.value != SessionState.Unlocked) {
            throw SessionLockedException()
        }
    }
}

private class GuardedOutput(private val out: OutputStream, private val guard: SessionGuard) : OutputStream() {
    override fun write(b: Int) {
        guard.check()
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        guard.check()
        out.write(b, off, len)
    }

    override fun flush() = out.flush()

    override fun close() = out.close()
}

private class GuardedInput(private val input: InputStream, private val guard: SessionGuard) : InputStream() {
    override fun read(): Int {
        guard.check()
        return input.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        guard.check()
        return input.read(b, off, len)
    }

    override fun close() = input.close()
}
