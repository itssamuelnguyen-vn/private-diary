package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.Password
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A manual backup (SPEC 7.3) into the document the user picked (`ACTION_CREATE_DOCUMENT`), wrapped with the kept KEKs
 * ([KekCopyKeeper]: the app password and the recovery key both open it) or, after the app password was typed again
 * ([Reauthenticated], counted, SPEC 4.2), with a separate backup password and the recovery key.
 *
 * Irreversible and long, so it must stay safe when the app locks or is killed half-way (lesson of the desktop
 * pending destructions): a marker (the document's URI, no content) is kept in settings_secure while it runs. The file
 * is written, then decrypted again IN FULL from the document itself; only then is the marker removed. Any failure,
 * and a lock (the database closes under the source), deletes the document and reports it; a marker found later
 * (process killed, or the lock kept it from being removed) is reported by [takeInterrupted], which deletes the
 * document if it is still there. So no half-written backup is ever left behind silently.
 */
class ManualBackup(
    private val keeper: KekCopyKeeper,
    private val engine: BackupEngine,
    private val documents: BackupDocuments,
    private val settings: SecureSettingsStore,
    private val keyfiles: KeyfileGateway,
    private val io: CoroutineDispatcher,
) {
    sealed interface Result {
        /** Written and checked in full. */
        class Done(val summary: BackupSummary) : Result

        /** A KEK copy is missing or stale: the app password and/or the recovery key must be typed first. */
        data class NeedsKeys(val missing: BackupKeks.Missing) : Result

        /** The app locked: the document was deleted (else [takeInterrupted] reports it after the unlock). */
        data object Interrupted : Result

        /** Could not be written or did not verify; the document was deleted, unless [deleted] is false. */
        data class Failed(val deleted: Boolean) : Result
    }

    /** A backup that did not finish earlier (killed or locked): reported once; [deleted] its document is gone. */
    data class Interrupted(val deleted: Boolean)

    /** What must be typed before a backup can run, or null when the kept KEKs are ready. */
    suspend fun keysNeeded(): BackupKeks.Missing? = when (val keks = keeper.forBackup()) {
        is BackupKeks.Ready -> null.also { keks.close() }
        is BackupKeks.Missing -> keks
    }

    /**
     * Backs the diary up into [uri]. With [separatePassword], [proof] must be an unused proof that the app password
     * was just typed again (it is spent); throws [IllegalArgumentException] otherwise.
     */
    suspend fun run(uri: String, separatePassword: Password? = null, proof: Reauthenticated? = null): Result {
        if (separatePassword != null) {
            require(proof != null && proof.consume()) { "A separate backup password needs the app password again" }
        }
        val keks = keeper.forBackup()
        if (keks is BackupKeks.Missing) {
            withContext(io) { documents.delete(uri) } // the empty document the picker created
            return Result.NeedsKeys(keks)
        }
        return (keks as BackupKeks.Ready).use { ready -> backUp(uri, ready, separatePassword) }
    }

    /**
     * The user picked [uri] but types a separate backup password first: the marker is set now, so the empty document
     * the picker created is never left behind (deleted by [abandon], or reported by [takeInterrupted]).
     */
    suspend fun claim(uri: String) = settings.put(PENDING_KEY, uri)

    /** The user gave up after picking [uri]: its document is deleted and the marker removed. */
    suspend fun abandon(uri: String) {
        withContext(NonCancellable + io) { documents.delete(uri) }
        settings.remove(PENDING_KEY)
    }

    /** Whether a backup was left unfinished earlier (shown on the settings page; [takeInterrupted] handles it). */
    suspend fun hasInterrupted(): Boolean = settings.get(PENDING_KEY) != null

    /** A backup left unfinished earlier, if any (its document deleted now if it is still there). */
    suspend fun takeInterrupted(): Interrupted? {
        val uri = settings.get(PENDING_KEY) ?: return null
        val deleted = withContext(io) { documents.delete(uri) }
        settings.remove(PENDING_KEY)
        return Interrupted(deleted)
    }

    private suspend fun backUp(uri: String, keks: BackupKeks.Ready, separatePassword: Password?): Result {
        settings.put(PENDING_KEY, uri)
        val pass = separatePassword?.let { password ->
            val params = withContext(io) { keyfiles.read().keyfile.kdf }
            withContext(io) { engine.passKekFor(password, params) }
        } ?: keks.pass
        return try {
            val summary = withContext(io) {
                val keys = BackupWrapKeys.FromKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                documents.openOutput(uri).use { engine.write(it, keys) }
                val check = BackupSecret.WithKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                documents.openInput(uri).use { engine.verify(it, check) }
            }
            settings.remove(PENDING_KEY)
            Result.Done(summary)
        } catch (e: CancellationException) {
            withContext(NonCancellable + io) { documents.delete(uri) }
            throw e
        } catch (expected: SessionLockedException) {
            // The marker cannot be removed while locked: the next unlock finds it ([takeInterrupted]).
            withContext(NonCancellable + io) { documents.delete(uri) }
            Result.Interrupted
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the operation (BackupException, IOException, provider errors): a failed backup, reported.
            failed(uri)
        } finally {
            if (pass !== keks.pass) pass.close()
        }
    }

    private suspend fun failed(uri: String): Result {
        val deleted = withContext(NonCancellable + io) { documents.delete(uri) }
        try {
            settings.remove(PENDING_KEY)
        } catch (expected: SessionLockedException) {
            // Locked meanwhile: the next unlock reports it ([takeInterrupted]).
        }
        return Result.Failed(deleted)
    }

    companion object {
        /** settings_secure: the URI of the backup being written (SPEC 7.3); never any content. */
        const val PENDING_KEY = "manual_backup_pending"
    }
}

/** "Kiểm tra file backup" (SPEC 7.4): decrypts and checks the whole file; writes nothing anywhere. */
class VerifyBackup(
    private val engine: BackupEngine,
    private val documents: BackupDocuments,
    private val io: CoroutineDispatcher,
) {
    sealed interface Result {
        class Ok(val summary: BackupSummary) : Result

        data object WrongSecret : Result

        data object NewerVersion : Result

        /** Not a backup of this app, cut short, or changed. */
        data object Damaged : Result

        /** The document could not be read. */
        data object Unreadable : Result
    }

    /** The caller keeps (and closes) [secret]'s password or recovery key. */
    suspend fun check(uri: String, secret: BackupSecret): Result = withContext(io) {
        try {
            Result.Ok(documents.openInput(uri).use { engine.verify(it, secret) })
        } catch (expected: app.privatediary.shared.backup.BackupException) {
            when (expected) {
                is app.privatediary.shared.backup.BackupException.WrongPassword,
                is app.privatediary.shared.backup.BackupException.WrongRecoveryKey -> Result.WrongSecret
                is app.privatediary.shared.backup.BackupException.NewerVersion -> Result.NewerVersion
                else -> Result.Damaged
            }
        } catch (expected: java.io.IOException) {
            Result.Unreadable
        } catch (expected: SecurityException) {
            Result.Unreadable
        }
    }
}
