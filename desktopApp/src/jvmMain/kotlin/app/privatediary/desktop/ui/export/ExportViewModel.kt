package app.privatediary.desktop.ui.export

import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.outbox.ExportReceipt
import app.privatediary.desktop.outbox.MarkSentConfirmation
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxExporter
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.shared.transfer.PackageException
import java.io.IOException
import java.nio.file.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why an export did not happen. */
enum class ExportError {
    PASSWORD_TOO_SHORT,
    PASSWORD_TOO_WEAK,
    NOTHING_READY,
    TARGET_EXISTS,
    WRITE_FAILED,
    PICKER_FAILED,

    /** A draft saved before the limit of SPEC 5.4 has too many tags. */
    TOO_MANY_TAGS_IN_DRAFT,

    /** The drafts together have too many different tags (SPEC 5.4). */
    TOO_MANY_TAGS,
}

/** The export dialog. The transfer password stays in the dialog's fields (SPEC 6.6). */
data class ExportUiState(
    val open: Boolean = false,
    /** The Ready drafts when the dialog opened (titles stay in RAM, as in the list). */
    val ready: List<DraftSummary> = emptyList(),
    val busy: Boolean = false,
    val error: ExportError? = null,
    /** File name of the package just written (the dialog then offers "mark as sent"). */
    val exportedName: String? = null,
) {
    val readyCount: Int get() = ready.size
}

/** The "mark as sent" question (SPEC 5.4): what would be destroyed, kept or is gone, and the package file. */
class MarkSentUiState(
    val confirmation: MarkSentConfirmation,
    val toDestroyTitles: List<String>,
    val changedCount: Int,
    val goneCount: Int,
    /** The exported file, still unchanged where it was written; null if moved or replaced. */
    val packageName: String?,
    val deletePackage: Boolean,
    val busy: Boolean = false,
) {
    fun withDeletePackage(on: Boolean) =
        MarkSentUiState(confirmation, toDestroyTitles, changedCount, goneCount, packageName, on, busy)

    override fun toString(): String = "MarkSentUiState(destroy=${toDestroyTitles.size})"
}

/**
 * Export of the Ready drafts to a `.pdpkg` with a transfer password (SPEC 5.4; ≥ 10 characters and zxcvbn ≥ 3,
 * checked again by the core), and the two-step "mark as sent" with confirmation. The receipt of the last export
 * lives in RAM only.
 */
class ExportViewModel(
    private val session: DesktopSession,
    private val exporter: OutboxExporter,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    private val beforeExport: suspend () -> Unit,
    private val titleOf: (String) -> String,
    private val onChanged: () -> Unit,
    private val onMarkedSent: (List<PendingDestroy>) -> Unit,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(ExportUiState())
    private val mutableMarkSent = MutableStateFlow<MarkSentUiState?>(null)
    private val mutableHasReceipt = MutableStateFlow(false)
    private var receipt: ExportReceipt? = null
        set(value) {
            field = value
            mutableHasReceipt.value = value != null
        }

    val state: StateFlow<ExportUiState> = mutableState.asStateFlow()
    val markSent: StateFlow<MarkSentUiState?> = mutableMarkSent.asStateFlow()

    /** Whether there is an export this session that "mark as sent" can use. */
    val hasReceipt: StateFlow<Boolean> = mutableHasReceipt.asStateFlow()

    fun open(ready: List<DraftSummary>) {
        mutableState.value = ExportUiState(open = true, ready = ready)
    }

    fun close() {
        mutableState.value = ExportUiState()
    }

    /** The app locked: the dialogs, their draft titles and this session's export receipt are dropped. */
    fun onLocked() {
        markDropped()
        receipt = null
        mutableMarkSent.value = null
        mutableState.value = ExportUiState()
    }

    /** The native "save as" dialog failed: say so in the dialog (only the error, never a path). */
    fun pickerFailed() = mutableState.update { it.copy(error = ExportError.PICKER_FAILED) }

    /** The dialog calls this with the chosen [target] and then wipes its fields at once. */
    fun export(target: Path, password: CharSequence) {
        if (state.value.busy) return
        val typed = password.toString()
        mutableState.update { it.copy(busy = true, error = null) }
        scope.launch {
            beforeExport()
            val result = withContext(io) { runExport(target, typed) }
            if (dropped) return@launch
            val name = result.first?.let { target.fileName.toString() }
            mutableState.update { it.copy(busy = false, error = result.second, exportedName = name) }
            if (result.first != null) receipt = result.first
        }
    }

    /** Step 1 of "mark as sent": what would happen now. Changes nothing. */
    fun prepareMarkSent() {
        val r = receipt ?: return
        background({ outbox { exporter.prepareMarkSent(it, r) } }) { confirmation ->
            if (confirmation == null) return@background
            mutableMarkSent.value = MarkSentUiState(
                confirmation = confirmation,
                toDestroyTitles = confirmation.toDestroy.map(titleOf),
                changedCount = confirmation.changedSinceExport.size,
                goneCount = confirmation.alreadyGone.size,
                packageName = confirmation.packageFile?.fileName?.toString(),
                deletePackage = confirmation.packageFile != null,
            )
        }
    }

    fun setDeletePackage(on: Boolean) = mutableMarkSent.update { it?.withDeletePackage(on) }

    fun cancelMarkSent() {
        mutableMarkSent.value = null
    }

    /**
     * Step 2, after the user confirmed: the question and this export's receipt go at once; the drafts still unchanged
     * since the export are destroyed (crypto-shredding) and the package deleted by [onMarkedSent], like a discard, so a
     * lock coming before the outbox is done never loses it (SPEC 5.3, 5.4).
     */
    fun confirmMarkSent() {
        val ui = mutableMarkSent.value ?: return
        val steps = try {
            exporter.claimMarkSent(ui.confirmation, ui.deletePackage && ui.packageName != null)
        } catch (expected: OutboxException.ConfirmationMismatch) {
            emptyList()
        }
        receipt = null
        mutableMarkSent.value = null
        close()
        onMarkedSent(steps)
    }

    private fun runExport(target: Path, password: String): Pair<ExportReceipt?, ExportError?> = try {
        outbox { exporter.exportWithPassword(it, target, password) } to null
    } catch (expected: OutboxException.TransferPasswordTooShort) {
        null to ExportError.PASSWORD_TOO_SHORT
    } catch (expected: OutboxException.TransferPasswordTooWeak) {
        null to ExportError.PASSWORD_TOO_WEAK
    } catch (expected: OutboxException.NothingReady) {
        null to ExportError.NOTHING_READY
    } catch (expected: OutboxException.TargetExists) {
        null to ExportError.TARGET_EXISTS
    } catch (expected: PackageException.TooManyTags) {
        null to if (expected.inOneItem) ExportError.TOO_MANY_TAGS_IN_DRAFT else ExportError.TOO_MANY_TAGS
    } catch (expected: PackageException) {
        null to ExportError.WRITE_FAILED
    } catch (expected: OutboxException) {
        null to ExportError.WRITE_FAILED
    } catch (expected: IOException) {
        null to ExportError.WRITE_FAILED
    }

    private fun <T> outbox(block: (app.privatediary.desktop.outbox.OutboxStore) -> T): T? = try {
        session.withOutbox(block)
    } catch (expected: SessionLockedException) {
        null
    }
}
