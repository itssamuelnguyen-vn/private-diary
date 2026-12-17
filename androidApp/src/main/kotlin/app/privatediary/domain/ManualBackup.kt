package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * - The file is written, then decrypted again IN FULL from the document itself; only then is the marker dropped (the
 *   commit point), and after it the time is recorded and the permission given back, outside the catch that deletes:
 *   a checked backup is never deleted (review 4b-3/4b-4 #1).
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
    private val now: () -> Long = System::currentTimeMillis,
    private val problems: BackupProblemLookup = BackupProblemLookup.NONE,
) {
    sealed interface Result {
        /** Written and checked in full. */
        class Done(val summary: BackupSummary) : Result

        /**
         * A KEK copy is missing or stale ([missing]); the document was deleted unless [deleted] is false, or kept
         * as it was ([untouched]: an existing file the user chose to overwrite, never written).
         */
        data class NeedsKeys(val missing: BackupKeks.Missing, val deleted: Boolean, val untouched: Boolean = false) :
            Result

        /** The app locked: the document was deleted (else the next unlock reports it), or kept [untouched]. */
        data class Interrupted(val name: String?, val deleted: Boolean, val untouched: Boolean = false) : Result

        /**
         * Could not be written or did not verify; deleted unless [deleted] is false, or kept [untouched].
         * [problem]: what the user can fix, when that is the reason (SPEC 7.1).
         */
        data class Failed(
            val name: String?,
            val deleted: Boolean,
            val untouched: Boolean = false,
            val problem: BackupProblem = BackupProblem.Unknown,
        ) : Result
    }

    /** A backup that did not finish earlier (killed or locked), reported once. */
    data class Interrupted(
        val name: String?,
        val deleted: Boolean,
        val untouched: Boolean = false,
        /** An existing file was just being opened and its place tells no size: whole, or cut off, or gone. */
        val unsure: Boolean = false,
    )

    /**
     * The user picked [uri]: the marker (with the name the provider shows) is set and a persistable permission kept
     * before anything else, so the empty document the picker created is never left behind unknown. Returns the name.
     */
    suspend fun claim(uri: String): String? = busy.withLock {
        val (name, size) = withContext(io) {
            documents.keep(uri)
            documents.displayName(uri) to documents.size(uri)
        }
        // Review fix-trash-purge-and-picker #1: a document that is not known to be empty is an existing file the user
        // chose to overwrite. It is never deleted before the backup starts writing over it.
        untouched.claimed(uri, existing = size != 0L)
        settings.put(PENDING_KEY, uri)
        if (name != null) settings.put(PENDING_NAME_KEY, name) else settings.remove(PENDING_NAME_KEY)
        name
    }

    private val untouched = UntouchedMark(settings, documents, io)

    /** One backup, or the clean-up after one, at a time: a backup the lock cut short may still be ending. */
    private val busy = Mutex()

    /**
     * The user gave up after picking [uri], or the screen failed: its document is deleted (true when gone) and the
     * marker removed if the app is still unlocked (else the next unlock reports it). Never throws.
     */
    suspend fun abandon(uri: String): Boolean = busy.withLock { abandonAfter(uri) }

    /** What must still be typed, after the app password was typed again (null: the kept KEKs are ready). */
    suspend fun keysNeeded(): BackupKeks.Missing? = when (val keks = keeper.forBackup()) {
        is BackupKeks.Ready -> null.also { keks.close() }
        is BackupKeks.Missing -> keks
    }

    /** Whether a backup was left unfinished earlier (shown on the settings page; [takeInterrupted] handles it). */
    suspend fun hasInterrupted(): Boolean = settings.get(PENDING_KEY) != null

    /** A backup left unfinished earlier, if any: its document is deleted now if still there, then forgotten. */
    suspend fun takeInterrupted(): Interrupted? = busy.withLock {
        val uri = settings.get(PENDING_KEY) ?: return@withLock null
        val name = settings.get(PENDING_NAME_KEY)
        val old = untouched.afterRestart(uri)
        val deleted = delete(uri, keep = old != OldContent.GONE)
        clearMarker(uri) // reported now, whatever the delete did
        Interrupted(name, deleted, untouched = old == OldContent.THERE, unsure = old == OldContent.UNKNOWN)
    }

    /**
     * Backs the diary up into [uri], which [claim] has marked. [proof]: the app password was just typed again; it is
     * spent here (throws [IllegalArgumentException] if missing or spent). With [separatePassword], that password and
     * the recovery key open the backup.
     */
    suspend fun run(uri: String, proof: Reauthenticated?, separatePassword: Password? = null): Result {
        require(proof != null && proof.consume()) { "A manual backup needs the app password typed again" }
        return busy.withLock {
            val name = settings.get(PENDING_NAME_KEY)
            val outcome = try {
                when (val keks = keeper.forBackup()) {
                    is BackupKeks.Ready -> keks.use { backUp(uri, it, separatePassword) }
                    is BackupKeks.Missing -> {
                        val kept = untouched.holds(uri)
                        Result.NeedsKeys(keks, abandonAfter(uri), kept)
                    }
                }
            } catch (e: CancellationException) {
                abandonAfter(uri)
                throw e
            } catch (expected: SessionLockedException) {
                val kept = untouched.holds(uri)
                Result.Interrupted(name, abandonAfter(uri), kept)
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Boundary of the operation (BackupException, IOException, database and provider errors): reported.
                val kept = untouched.holds(uri)
                val problem = withContext(NonCancellable) { problems.problemOrUnknown(e) }
                Result.Failed(name, abandonAfter(uri), kept, problem)
            }
            if (outcome is Result.Done) recorded(uri)
            outcome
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
                // What can refuse the diary is checked before the file is opened: a file chosen to be overwritten
                // stays as it was (review 2026-12-17).
                engine.check()
                // Opened first: until that has worked, an existing file is as it was and is never deleted.
                untouched.opening(uri)
                GuardedOutput(documents.openOutput(uri), guard::check).use { out ->
                    untouched.writingOver(uri)
                    engine.write(out, keys)
                }
                val check = BackupSecret.WithKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedInput(documents.openInput(uri), guard::check).use { engine.verify(it, check) }
            }
            guard.check()
            clearMarker(uri) // the commit point: from here on the document is a checked backup, never deleted
            return Result.Done(summary)
        } finally {
            separate?.close()
        }
    }

    /**
     * After the commit point (review 4b-3/4b-4 #1): the time for the settings page and its reminder, and the
     * permission given back. Outside the operation's catch, so a failure here never deletes the checked backup.
     */
    private suspend fun recorded(uri: String) {
        try {
            settings.put(BackupKeys.LAST_BACKUP, now().toString())
            // The diary was backed up whole: what the automatic backup waited a day for is fixed (review #113 #2).
            if (AutoBackupError.parse(settings.get(BackupKeys.AUTO_ERROR))?.second == AutoBackupError.CONTENT) {
                settings.remove(BackupKeys.AUTO_ERROR)
            }
            withContext(io) { documents.release(uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the bookkeeping (locked, database or provider error): the backup is done and kept; only the
            // "last backup" line stays at the previous one, and an unreleased permission is harmless.
        }
    }

    /**
     * Deletes [uri] (true when it is gone) and drops the marker if the database still allows it. An existing file the
     * user chose to overwrite and that was never written is kept as it was (true: nothing unusable is left).
     */
    private suspend fun abandonAfter(uri: String): Boolean = withContext(NonCancellable) {
        val deleted = delete(uri, keep = untouched.holds(uri))
        try {
            clearMarker(uri)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked (SessionLockedException) or a database error: the marker stays and the next unlock reports this
            // backup ([takeInterrupted]). Boundary of a cleanup that must not hide the original outcome.
        }
        deleted
    }

    /** [keep]: an existing file never written ([UntouchedMark]): only the permission is given back. */
    private suspend fun delete(uri: String, keep: Boolean = false): Boolean = withContext(NonCancellable + io) {
        if (keep) {
            documents.release(uri)
            return@withContext true
        }
        val result = documents.delete(uri)
        if (result != DeleteResult.FAILED) documents.release(uri)
        result != DeleteResult.FAILED
    }


    /** Drops the marker only if it still names [uri] (a later backup may have set its own, review 4b-2 #9). */
    private suspend fun clearMarker(uri: String) {
        if (settings.get(PENDING_KEY) == uri) {
            settings.remove(PENDING_KEY)
            settings.remove(PENDING_NAME_KEY)
            untouched.clear()
        }
    }

    companion object {
        /** settings_secure: the URI of the backup being written (SPEC 7.3); never any content. */
        const val PENDING_KEY = "manual_backup_pending"

        /** settings_secure: its display name, so every report names the file. */
        const val PENDING_NAME_KEY = "manual_backup_pending_name"

        /** settings_secure: the pending uri is an existing file chosen to overwrite and not written yet (keep it). */
        const val PENDING_UNTOUCHED_KEY = "manual_backup_pending_untouched"

        /** settings_secure: that file was about to be opened for writing, which cuts off what it holds. */
        const val PENDING_OPENING_KEY = "manual_backup_pending_opening"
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
    keyfiles: KeyfileGateway,
    gate: PasswordGate,
    io: CoroutineDispatcher,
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

    private val tries = BackupPasswordTries(documents, keyfiles, gate, io)

    /** The caller keeps (and closes) [secret]'s password or recovery key. */
    suspend fun check(uri: String, secret: BackupSecret): Result = mapErrors {
        val attempt = tries.attempt(uri, secret, engine::passwordSalt) {
            documents.openInput(uri).use { engine.verify(it, secret) }
        }
        when (attempt) {
            is BackupPasswordTries.Attempt.Ok -> Result.Ok(attempt.value)
            BackupPasswordTries.Attempt.Wrong -> Result.WrongSecret
            is BackupPasswordTries.Attempt.LockedOut -> Result.LockedOut(attempt.remainingMs)
        }
    }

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

/** What is known of the content an existing file had before the backup ([UntouchedMark.afterRestart]). */
private enum class OldContent { THERE, GONE, UNKNOWN }

/**
 * Review fix-trash-purge-and-picker #1: the uri [ManualBackup.claim] found not known to be empty (an existing file the
 * user chose to overwrite) and not written yet: it is kept, never deleted. In RAM, and in settings_secure for the
 * report after a process death.
 */
private class UntouchedMark(
    private val settings: SecureSettingsStore,
    private val documents: BackupDocuments,
    private val io: CoroutineDispatcher,
) {
    private var uri: String? = null

    /** The document whose old content this process has cut off, whatever the persisted mark still says. */
    private var writtenOver: String? = null

    suspend fun claimed(uri: String, existing: Boolean) {
        writtenOver = null
        clear()
        this.uri = if (existing) uri else null
        if (existing) settings.put(ManualBackup.PENDING_UNTOUCHED_KEY, uri)
    }

    /** Also looks at the file: a provider may cut it off and fail to open it all the same. */
    suspend fun holds(uri: String): Boolean = this.uri == uri && sizeOf(uri) != 0L

    /**
     * After a process death (RAM lost), or a lock that kept the mark: from the persisted marks and the size. Killed
     * right after opening it, the file is empty; a place that tells no size, or a file that is gone, says nothing.
     */
    suspend fun afterRestart(uri: String): OldContent {
        if (writtenOver == uri || settings.get(ManualBackup.PENDING_UNTOUCHED_KEY) != uri) return OldContent.GONE
        val size = sizeOf(uri)
        val opening = settings.get(ManualBackup.PENDING_OPENING_KEY) == uri
        return when {
            size == 0L -> OldContent.GONE
            size == null && opening -> OldContent.UNKNOWN
            else -> OldContent.THERE
        }
    }

    /** Right before the document is opened. */
    suspend fun opening(uri: String) {
        if (this.uri == uri) settings.put(ManualBackup.PENDING_OPENING_KEY, uri)
    }

    /**
     * The document was opened for writing, which cut off its earlier content: from here on a failure deletes it, also
     * when the persisted mark cannot be removed (locked).
     */
    suspend fun writingOver(uri: String) {
        if (this.uri != uri) return
        this.uri = null
        writtenOver = uri
        clear()
    }

    suspend fun clear() {
        settings.remove(ManualBackup.PENDING_UNTOUCHED_KEY)
        settings.remove(ManualBackup.PENDING_OPENING_KEY)
    }

    private suspend fun sizeOf(uri: String): Long? = withContext(NonCancellable + io) { documents.size(uri) }
}
