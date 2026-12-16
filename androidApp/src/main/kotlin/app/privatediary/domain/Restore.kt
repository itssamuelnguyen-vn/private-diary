package app.privatediary.domain

import app.privatediary.data.TrashPolicy
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Restoring a backup (SPEC 7.5, phase 4b-3). Two steps, as the screen asks for them:
 *
 * 1. [open]: the file the user picked is decrypted and checked IN FULL (pass 1, SPEC 7.2); nothing is touched. The
 *    checked backup and its key stay here, never in a ViewModel (SPEC 6.6), until [run] or [discard]; a lock wipes it.
 * 2. [run]: Gộp or Thay thế. A marker is committed to settings_secure first; then the second pass writes the diary
 *    in ONE transaction ([RestoreSink]) and removes the marker inside it. So:
 *    - an error (damaged or changed file, unreadable document, database error) rolls everything back and is reported;
 *    - a lock or leaving the screen stops it at the next read or write ([SessionGuard]) and rolls back;
 *    - a process killed half-way is rolled back by SQLite; the marker is still there, so the next unlock reports
 *      "the restore did not finish, the diary is unchanged" ([takeInterrupted]).
 *    Image files written by a restore that did not commit are deleted at once (a killed one leaves them to the orphan
 *    sweep at the next database open); the files of the images it replaced are deleted only after the commit.
 */
class Restore(
    private val reader: RestoreReader,
    private val documents: BackupDocuments,
    private val transactions: RestoreTransactions,
    private val files: AttachmentStore,
    private val settings: SecureSettingsStore,
    private val tries: BackupPasswordTries,
    private val session: SessionManager,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    /** After a restore that replaced everything: applies the theme and the language, and reads the others again. */
    private val showSettings: suspend (outside: Map<String, String>) -> Unit = {},
) {
    sealed interface OpenResult {
        /** Checked in full. [diaryEmpty]: there is nothing to merge with or replace (a new phone). */
        class Ready(val summary: BackupSummary, val diaryEmpty: Boolean) : OpenResult

        data object WrongSecret : OpenResult

        /** Too many wrong tries of the app password ([remainingMs] left), SPEC 4.2. */
        data class LockedOut(val remainingMs: Long) : OpenResult

        data object NewerVersion : OpenResult

        /** Not a backup of this app, cut short, or changed. */
        data object Damaged : OpenResult

        data object Unreadable : OpenResult
    }

    enum class Failure {
        /** The file is not a valid backup, or changed between the two passes. */
        DAMAGED,

        /** The document could not be read. */
        UNREADABLE,

        /** The database or the image files could not be written. */
        STORAGE,
    }

    sealed interface Result {
        data class Done(val report: RestoreReport) : Result

        /** The app locked: nothing changed (else the next unlock says so). */
        data object Interrupted : Result

        /** Nothing changed. */
        data class Failed(val failure: Failure) : Result

        /** No checked backup (never opened, given up, or wiped by a lock): pick the file again. */
        data object NotOpened : Result
    }

    private class Pending(val uri: String, val opened: OpenedBackup)

    private val guard = Any()
    private var pending: Pending? = null

    init {
        session.addLockListener { discard() }
    }

    /** Checks the file at [uri] with [secret] (the caller keeps and closes it). Replaces an earlier checked file. */
    suspend fun open(uri: String, secret: BackupSecret): OpenResult = try {
        discard()
        // Like the second pass: a lock (or leaving the screen) stops the check at the next read, so no key or plaintext
        // is processed after it (review 4b-3/4b-4 #6). It throws SessionLockedException or CancellationException.
        val guard = SessionGuard(session, currentCoroutineContext()[Job])
        val attempt = tries.attempt(uri, secret, reader::passwordSalt, discard = OpenedBackup::close) {
            GuardedInput(documents.openInput(uri), guard::check).use { reader.open(it, secret) }
        }
        when (attempt) {
            is BackupPasswordTries.Attempt.Ok -> ready(uri, attempt.value)
            BackupPasswordTries.Attempt.Wrong -> OpenResult.WrongSecret
            is BackupPasswordTries.Attempt.LockedOut -> OpenResult.LockedOut(attempt.remainingMs)
        }
    } catch (expected: BackupException.NewerVersion) {
        OpenResult.NewerVersion
    } catch (expected: BackupException) {
        OpenResult.Damaged
    } catch (expected: IOException) {
        OpenResult.Unreadable
    } catch (expected: SecurityException) {
        OpenResult.Unreadable
    }

    private suspend fun ready(uri: String, opened: OpenedBackup): OpenResult =
        opened.discardOnFailure(OpenedBackup::close) {
            val empty = transactions.diaryIsEmpty()
            synchronized(guard) {
                pending?.opened?.close()
                pending = Pending(uri, opened)
            }
            OpenResult.Ready(opened.summary, empty)
        }

    /** Gives up the checked backup: its key is wiped. */
    fun discard() {
        synchronized(guard) { pending.also { pending = null } }?.opened?.close()
    }

    /** Writes the checked backup into the diary with [mode] (see the class comment). */
    suspend fun run(mode: RestoreMode): Result {
        val taken = synchronized(guard) { pending.also { pending = null } } ?: return Result.NotOpened
        return taken.opened.use { opened ->
            try {
                settings.put(PENDING_KEY, MARKER_VALUE)
                restoreInTransaction(taken.uri, opened, mode)
            } catch (expected: SessionLockedException) {
                Result.Interrupted // the marker, if written, stays: the next unlock reports it
            }
        }
    }

    private suspend fun restoreInTransaction(uri: String, opened: OpenedBackup, mode: RestoreMode): Result {
        val sessionGuard = SessionGuard(session, currentCoroutineContext()[Job])
        var sink: RestoreSink? = null
        var committed = false
        try {
            // NonCancellable: a cancellation must never be reported for a transaction that committed. Cancelling
            // still stops the restore: the guard sees the cancelled job at the next read or write and rolls back.
            val report = withContext(NonCancellable + io) {
                transactions.inTransaction { store ->
                    val cutoff = TrashPolicy.purgeCutoff(clock())
                    val writer = RestoreSink(store, files, mode, sessionGuard::check, cutoff).also { sink = it }
                    GuardedInput(documents.openInput(uri), sessionGuard::check).use { reader.read(it, opened, writer) }
                    sessionGuard.check()
                    store.removeSetting(PENDING_KEY)
                    writer.report()
                }.also { committed = true }
            }
            withContext(NonCancellable + io) { sink?.oldFiles?.forEach(files::delete) }
            if (mode == RestoreMode.REPLACE) show(sink?.outsideSettings.orEmpty())
            return Result.Done(report)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown or reported below
            if (committed) throw t
            withContext(NonCancellable + io) { sink?.newFiles?.forEach(files::delete) }
            return failed(t)
        }
    }

    /** The diary is restored whatever happens here: a theme or a language that cannot be set stays as it was. */
    private suspend fun show(outside: Map<String, String>) = withContext(NonCancellable) {
        try {
            showSettings(outside)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked meanwhile, or a settings file that cannot be written: see above.
        }
    }

    /** The restore did not commit: nothing changed. Reported now, so the marker goes when the database allows it. */
    private suspend fun failed(t: Throwable): Result {
        if (t is SessionLockedException) return Result.Interrupted
        withContext(NonCancellable) { clearMarker() }
        return when (t) {
            is CancellationException -> throw t
            is BackupException -> Result.Failed(Failure.DAMAGED)
            is IOException, is SecurityException -> Result.Failed(Failure.UNREADABLE)
            is Exception -> Result.Failed(Failure.STORAGE) // boundary: database or file errors, reported
            else -> throw t
        }
    }

    private suspend fun clearMarker() {
        try {
            settings.remove(PENDING_KEY)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked meanwhile or a database error: the next unlock reports it ("diary unchanged", which is true).
        }
    }

    /** Whether a restore was cut short earlier (shown on the settings page). */
    suspend fun hasInterrupted(): Boolean = settings.get(PENDING_KEY) != null

    /** A restore cut short earlier (lock or kill; the diary is unchanged): true once, then forgotten. */
    suspend fun takeInterrupted(): Boolean {
        if (settings.get(PENDING_KEY) == null) return false
        settings.remove(PENDING_KEY)
        return true
    }

    companion object {
        /** settings_secure: a restore is running (SPEC 7.5); removed inside its transaction. No content. */
        const val PENDING_KEY = "restore_pending"
        private const val MARKER_VALUE = "1"
        private const val REPLACE_WORD = "THAY TH\u1EBE"

        /**
         * SPEC 7.5 step 4: Thay thế only after the user typed "THAY THẾ", in any case and with any spacing between
         * the words. Normalized to NFC first: Telex keyboards may send the decomposed form.
         */
        fun isReplaceConfirmation(typed: String): Boolean {
            val words = Normalizer.normalize(typed, Normalizer.Form.NFC).uppercase(Locale.ROOT).trim().split(SPACES)
            return words.joinToString(" ") == REPLACE_WORD
        }

        private val SPACES = Regex("\\s+")
    }
}
