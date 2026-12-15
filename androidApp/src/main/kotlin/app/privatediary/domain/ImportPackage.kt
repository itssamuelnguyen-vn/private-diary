package app.privatediary.domain

import app.privatediary.data.Uuid7
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.PackageItemPreview
import app.privatediary.shared.transfer.PackageSummary
import app.privatediary.shared.transfer.WrapMethod
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Importing a `.pdpkg` from the laptop (SPEC 5.4, phase 5d), built like the restore of phase 4b ([Restore]):
 *
 * 1. [inspect]: the header only. A package for a paired phone (`device`, phase 6) is refused before any key
 *    derivation.
 * 2. [open]: pass 1 with the transfer password: the whole package decrypted and checked, nothing written. The
 *    checked package and its key stay here, never in a ViewModel (SPEC 6.6), until [run] or [discard]; a lock wipes
 *    it. Tries of the transfer password do not count toward the lock screen (SPEC 4.2 lists what counts; the file
 *    can be attacked off the phone anyway).
 * 3. [run]: the free space is checked first ([requiredBytes]); then a marker is committed to settings_secure, and
 *    pass 2 writes the items in ONE transaction ([PackageImportSink]) that also removes the marker. An error rolls
 *    everything back; a lock or leaving the screen stops it at the next read or write ([SessionGuard]); a process
 *    killed half-way is rolled back by SQLite and the marker makes the next unlock report it ([takeInterrupted]).
 *    Image files of an import that did not commit are deleted at once (a killed one leaves them to the orphan sweep
 *    at the next database open).
 * 4. [deletePackage]: only when the user said yes after the import (owner's addition A).
 */
class ImportPackage(
    private val reader: PackageImportReader,
    private val documents: BackupDocuments,
    private val transactions: RestoreTransactions,
    private val files: AttachmentStore,
    private val settings: SecureSettingsStore,
    private val session: SessionManager,
    private val space: FreeSpace,
    private val io: CoroutineDispatcher,
    private val newId: () -> String = { Uuid7.generate() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Inspected {
        data object NeedsPassword : Inspected

        /** Encrypted to a paired phone's key (phase 6): export it again with a transfer password. */
        data object ForPairedPhone : Inspected

        data object NewerVersion : Inspected

        data object Damaged : Inspected

        data object Unreadable : Inspected
    }

    sealed interface OpenResult {
        /** Checked in full: the confirmation list; [alreadyHere] are the items already on the phone (skipped). */
        class Ready(val summary: PackageSummary, val preview: List<PackageItemPreview>, val alreadyHere: Set<String>) :
            OpenResult

        data object WrongPassword : OpenResult

        data object ForPairedPhone : OpenResult

        /** Argon2id could not get its memory (up to 256 MiB). */
        data object NotEnoughMemory : OpenResult

        data object NewerVersion : OpenResult

        /** Not a transfer package of this app, cut short, or changed. */
        data object Damaged : OpenResult

        data object Unreadable : OpenResult
    }

    enum class Failure {
        /** The file is not a valid package, or changed between the two passes. */
        DAMAGED,

        /** The document could not be read. */
        UNREADABLE,

        /** The database or the image files could not be written. */
        STORAGE,
    }

    sealed interface Result {
        /** Imported; [uri] is the package, which the user may now choose to delete. */
        data class Done(val report: ImportReport, val uri: String) : Result

        /** Refused before anything was written; the checked package stays, so it can be tried again. */
        data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : Result

        /** The app locked: nothing changed (the next unlock says so). */
        data object Interrupted : Result

        /** Nothing changed. */
        data class Failed(val failure: Failure) : Result

        /** No checked package (never opened, given up, or wiped by a lock): pick the file again. */
        data object NotOpened : Result
    }

    sealed interface PackageDeletion {
        data object Deleted : PackageDeletion

        /** The provider refused: the user deletes [name] by hand. */
        data class NotDeleted(val name: String?) : PackageDeletion
    }

    private class Pending(val uri: String, val opened: OpenedPackage)

    private val guard = Any()
    private var pending: Pending? = null

    init {
        session.addLockListener { discard() }
    }

    /** Reads the header of the file at [uri]. */
    suspend fun inspect(uri: String): Inspected = try {
        when (withContext(io) { documents.openInput(uri).use(reader::wrapMethod) }) {
            WrapMethod.PASSWORD -> Inspected.NeedsPassword
            WrapMethod.DEVICE -> Inspected.ForPairedPhone
        }
    } catch (expected: PackageException.NewerVersion) {
        Inspected.NewerVersion
    } catch (expected: PackageException) {
        Inspected.Damaged
    } catch (expected: IOException) {
        Inspected.Unreadable
    } catch (expected: SecurityException) {
        Inspected.Unreadable
    }

    /** Pass 1 of the file at [uri] with the transfer [password] (the caller keeps and closes it). */
    suspend fun open(uri: String, password: Password): OpenResult {
        discard()
        return when (inspect(uri)) {
            Inspected.NeedsPassword -> verify(uri, password)
            Inspected.ForPairedPhone -> OpenResult.ForPairedPhone
            Inspected.NewerVersion -> OpenResult.NewerVersion
            Inspected.Damaged -> OpenResult.Damaged
            Inspected.Unreadable -> OpenResult.Unreadable
        }
    }

    private suspend fun verify(uri: String, password: Password): OpenResult =
        try {
            // A lock (or leaving the screen) stops pass 1 at the next read: no key or plaintext is processed after it
            // (review 4b-3/4b-4 #6). It throws SessionLockedException or CancellationException.
            val sessionGuard = SessionGuard(session, currentCoroutineContext()[Job])
            val opened = withContext(io) {
                GuardedInput(documents.openInput(uri), sessionGuard::check).use { reader.open(it, password) }
            }
            ready(uri, opened)
        } catch (expected: PackageException.WrongPassword) {
            OpenResult.WrongPassword
        } catch (expected: PackageException.NewerVersion) {
            OpenResult.NewerVersion
        } catch (expected: PackageException) {
            OpenResult.Damaged
        } catch (expected: CryptoException.KdfFailed) {
            OpenResult.NotEnoughMemory
        } catch (expected: IOException) {
            OpenResult.Unreadable
        } catch (expected: SecurityException) {
            OpenResult.Unreadable
        }

    private suspend fun ready(uri: String, opened: OpenedPackage): OpenResult = try {
        val ids = opened.preview.map { it.itemId }
        val here = transactions.inTransaction { store -> ids.filterTo(HashSet()) { store.entryUpdatedAt(it) != null } }
        synchronized(guard) {
            pending?.opened?.close()
            pending = Pending(uri, opened)
        }
        OpenResult.Ready(opened.summary, opened.preview, here)
    } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: the key is wiped first
        opened.close()
        throw t
    }

    /** Gives up the checked package: its key is wiped. */
    fun discard() {
        synchronized(guard) { pending.also { pending = null } }?.opened?.close()
    }

    /** Writes the checked package into the diary (see the class comment). */
    suspend fun run(): Result {
        val taken = synchronized(guard) { pending.also { pending = null } } ?: return Result.NotOpened
        val needed = requiredBytes(taken.opened.summary)
        val available = try {
            withContext(io) { space.availableBytes() }
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: the key is wiped first
            taken.opened.close() // review phase-5d #1: an error or a cancellation here must not keep PK
            throw t
        }
        return if (available < needed) {
            // Nothing written: the checked package stays (unless a lock wiped it meanwhile), to try again.
            synchronized(guard) { if (pending == null) pending = taken else taken.opened.close() }
            if (session.state.value != SessionState.Unlocked) discard()
            Result.NotEnoughSpace(needed, available)
        } else {
            taken.opened.use { opened ->
                try {
                    settings.put(PENDING_KEY, MARKER_VALUE)
                    importInTransaction(taken.uri, opened)
                } catch (expected: SessionLockedException) {
                    Result.Interrupted // the marker, if written, stays: the next unlock reports it
                }
            }
        }
    }

    private suspend fun importInTransaction(uri: String, opened: OpenedPackage): Result {
        val sessionGuard = SessionGuard(session, currentCoroutineContext()[Job])
        var sink: PackageImportSink? = null
        var committed = false
        try {
            // NonCancellable: a cancellation must never be reported for a transaction that committed. Cancelling
            // still stops the import: the guard sees the cancelled job at the next read or write and rolls back.
            val report = withContext(NonCancellable + io) {
                transactions.inTransaction { store ->
                    val writer = PackageImportSink(store, files, sessionGuard::check, newId, clock()).also { sink = it }
                    GuardedInput(documents.openInput(uri), sessionGuard::check).use { reader.read(it, opened, writer) }
                    sessionGuard.check()
                    store.removeSetting(PENDING_KEY)
                    writer.report()
                }.also { committed = true }
            }
            return Result.Done(report, uri)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown or reported below
            if (committed) throw t
            withContext(NonCancellable + io) { sink?.newFiles?.forEach(files::delete) }
            return failed(t)
        }
    }

    /** The import did not commit: nothing changed. Reported now, so the marker goes when the database allows it. */
    private suspend fun failed(t: Throwable): Result {
        if (t is SessionLockedException) return Result.Interrupted
        withContext(NonCancellable) {
            try {
                settings.remove(PENDING_KEY)
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Locked meanwhile or a database error: the next unlock reports it ("diary unchanged", which is true).
            }
        }
        return when (t) {
            is CancellationException -> throw t
            is PackageException -> Result.Failed(Failure.DAMAGED)
            is IOException, is SecurityException -> Result.Failed(Failure.UNREADABLE)
            is Exception -> Result.Failed(Failure.STORAGE) // boundary: database or file errors, reported
            else -> throw t
        }
    }

    /**
     * Owner's addition A: deletes the package file, only after the user agreed. The package is protected only by the
     * transfer password, and deleting it also lowers the risk of importing it again (SPEC 5.4, known limit).
     */
    suspend fun deletePackage(uri: String): PackageDeletion = withContext(NonCancellable + io) {
        val name = documents.displayName(uri)
        if (documents.delete(uri) == DeleteResult.FAILED) PackageDeletion.NotDeleted(name) else PackageDeletion.Deleted
    }

    /** Whether an import was cut short earlier (shown on the settings page). */
    suspend fun hasInterrupted(): Boolean = settings.get(PENDING_KEY) != null

    /** An import cut short earlier (lock or kill; the diary is unchanged): true once, then forgotten. */
    suspend fun takeInterrupted(): Boolean {
        if (settings.get(PENDING_KEY) == null) return false
        settings.remove(PENDING_KEY)
        return true
    }

    companion object {
        /** settings_secure: an import is running (SPEC 5.4); removed inside its transaction. No content. */
        const val PENDING_KEY = "package_import_pending"
        private const val MARKER_VALUE = "1"

        /** Room for the database's own growth (WAL, FTS, indexes) and for the phone itself. */
        const val SAFETY_MARGIN_BYTES = 64L * 1024 * 1024

        /** Text is stored in the row, the FTS index and the WAL before a checkpoint. */
        private const val TEXT_FACTOR = 4

        /** Encrypted image files: a header and 17 bytes per 64 KiB chunk; 1/32 is far more. */
        private const val IMAGE_OVERHEAD_DIVISOR = 32

        /**
         * Owner's addition B: the free space an import of [summary] needs, from the sizes the package declares
         * (checked by pass 1): images plus their encryption overhead, text times [TEXT_FACTOR], plus
         * [SAFETY_MARGIN_BYTES].
         */
        fun requiredBytes(summary: PackageSummary): Long =
            summary.attachmentBytes + summary.attachmentBytes / IMAGE_OVERHEAD_DIVISOR +
                summary.itemBytes * TEXT_FACTOR + SAFETY_MARGIN_BYTES
    }
}
