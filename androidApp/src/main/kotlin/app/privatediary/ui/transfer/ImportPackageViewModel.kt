package app.privatediary.ui.transfer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.ImportReport
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.transfer.PackageItemPreview
import app.privatediary.shared.transfer.PackageSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where the import flow is (SPEC 5.4). The checked package and its key stay in [ImportPackage], never here. */
sealed interface ImportStep {
    data object Idle : ImportStep

    data object Checking : ImportStep

    /** The file [uri] can be opened with a transfer password; [error] after a failed try. */
    data class AskPassword(val uri: String, val error: ImportPackage.OpenResult? = null) : ImportStep

    /** The file cannot be imported at all (paired-phone package, newer version, damaged, unreadable). */
    data class Refused(val why: ImportPackage.Inspected) : ImportStep

    /** Checked in full: the list to confirm; [spaceShort] after a refused try for lack of free space. */
    class Ready(
        val summary: PackageSummary,
        val preview: List<PackageItemPreview>,
        val alreadyHere: Set<String>,
        val spaceShort: ImportPackage.Result.NotEnoughSpace? = null,
    ) : ImportStep

    data object Running : ImportStep

    /** Imported. Then the user is ASKED whether to delete the package file ([deletion] null: not answered yet). */
    data class Done(val report: ImportReport, val uri: String, val deletion: Deletion? = null) : ImportStep

    data class Failed(val failure: ImportPackage.Failure?) : ImportStep

    data object Interrupted : ImportStep
}

/** The answer to "Xoá file gói?" and what came of it. */
sealed interface Deletion {
    data object Kept : Deletion

    data object Deleting : Deletion

    data object Deleted : Deletion

    data class NotDeleted(val name: String?) : Deletion

    /** Not asked: the file came from another app, which keeps it. */
    data object Elsewhere : Deletion
}

class ImportPackageViewModel(private val import: ImportPackage) : ViewModel() {
    var step by mutableStateOf<ImportStep>(ImportStep.Idle)
        private set

    /** Another app handed over a package while one was being imported: it was not opened. */
    var ignored by mutableStateOf(false)
        private set
    private var fromOtherApp = false

    /** The picker returned [uri] (null: cancelled). */
    fun picked(uri: String?) {
        fromOtherApp = false
        ignored = false
        if (uri == null) step = ImportStep.Idle else inspect(uri)
    }

    /** Another app handed over the package [uri] (SPEC 5.4, phase 3f-2). One that is being imported goes first. */
    fun received(uri: String) {
        ignored = isBusy()
        if (ignored) return
        fromOtherApp = true
        inspect(uri)
    }

    private fun isBusy() = when (val now = step) {
        ImportStep.Idle, is ImportStep.Refused, is ImportStep.Failed, ImportStep.Interrupted -> false
        is ImportStep.Done -> now.deletion == null || now.deletion == Deletion.Deleting
        ImportStep.Checking, is ImportStep.AskPassword, is ImportStep.Ready, ImportStep.Running -> true
    }

    private fun inspect(uri: String) {
        step = ImportStep.Checking
        guarded {
            step = when (val r = import.inspect(uri)) {
                ImportPackage.Inspected.NeedsPassword -> ImportStep.AskPassword(uri)
                else -> ImportStep.Refused(r)
            }
        }
    }

    fun withPassword(password: Password) {
        val asked = step as? ImportStep.AskPassword ?: return password.close()
        step = ImportStep.Checking
        guarded {
            try {
                step = when (val r = import.open(asked.uri, password)) {
                    is ImportPackage.OpenResult.Ready -> ImportStep.Ready(r.summary, r.preview, r.alreadyHere)
                    else -> asked.copy(error = r)
                }
            } finally {
                password.close()
            }
        }
    }

    fun confirm() {
        val ready = step as? ImportStep.Ready ?: return
        step = ImportStep.Running
        guarded {
            step = when (val r = import.run()) {
                is ImportPackage.Result.Done ->
                    ImportStep.Done(r.report, r.uri, if (fromOtherApp) Deletion.Elsewhere else null)
                is ImportPackage.Result.NotEnoughSpace ->
                    ImportStep.Ready(ready.summary, ready.preview, ready.alreadyHere, spaceShort = r)
                ImportPackage.Result.Interrupted -> ImportStep.Interrupted
                is ImportPackage.Result.Failed -> ImportStep.Failed(r.failure)
                ImportPackage.Result.NotOpened -> ImportStep.Idle
            }
        }
    }

    /** The user said yes to "Xoá file gói?". */
    fun deletePackage() {
        val done = step as? ImportStep.Done ?: return
        if (done.deletion != null) return
        step = done.copy(deletion = Deletion.Deleting)
        guarded {
            step = done.copy(
                deletion = when (val r = import.deletePackage(done.uri)) {
                    ImportPackage.PackageDeletion.Deleted -> Deletion.Deleted
                    is ImportPackage.PackageDeletion.NotDeleted -> Deletion.NotDeleted(r.name)
                },
            )
        }
    }

    /** The user said no: the file stays where it is. */
    fun keepPackage() {
        val done = step as? ImportStep.Done ?: return
        if (done.deletion == null) step = done.copy(deletion = Deletion.Kept)
    }

    /** Back to the start; the checked package's key is wiped. */
    fun cancel() {
        import.discard()
        ignored = false
        step = ImportStep.Idle
    }

    /** Boundary of a UI action: an unexpected error is reported, never a crash; nothing was changed by it. */
    private fun guarded(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the screen: any other failure shows the failed step, never a crash.
            import.discard()
            step = ImportStep.Failed(null)
        }
    }

    override fun onCleared() {
        import.discard()
    }
}
