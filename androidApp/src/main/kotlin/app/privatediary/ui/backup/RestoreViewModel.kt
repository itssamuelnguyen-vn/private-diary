package app.privatediary.ui.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.Restore
import app.privatediary.domain.RestoreMode
import app.privatediary.domain.RestoreReport
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where the restore flow is (SPEC 7.5). The checked backup and its key stay in [Restore], never here (SPEC 6.6). */
sealed interface RestoreStep {
    data object Idle : RestoreStep

    /** The file [uri] is picked: its password or recovery key is asked; [error] after a failed try. */
    data class AskSecret(val uri: String, val error: Restore.OpenResult? = null, val typo: Boolean = false) :
        RestoreStep

    data object Checking : RestoreStep

    /** Checked in full: the summary, then Gộp / Thay thế ([diaryEmpty]: only "Khôi phục"). */
    class Ready(val summary: BackupSummary, val diaryEmpty: Boolean) : RestoreStep

    data object Running : RestoreStep

    class Done(val report: RestoreReport) : RestoreStep

    data class Failed(val failure: Restore.Failure?) : RestoreStep

    data object Interrupted : RestoreStep
}

class RestoreViewModel(private val restore: Restore) : ViewModel() {
    var step by mutableStateOf<RestoreStep>(RestoreStep.Idle)
        private set

    /** The picker returned [uri] (null: cancelled). */
    fun picked(uri: String?) {
        step = if (uri == null) RestoreStep.Idle else RestoreStep.AskSecret(uri)
    }

    fun withPassword(password: Password) = open(BackupSecret.WithPassword(password)) { password.close() }

    fun withRecoveryKey(typed: CharSequence) {
        val asked = step as? RestoreStep.AskSecret ?: return
        val key = try {
            RecoveryKey.parse(typed)
        } catch (expected: CryptoException.RecoveryKeyTypo) {
            step = asked.copy(error = null, typo = true)
            return
        }
        open(BackupSecret.WithRecoveryKey(key)) { key.close() }
    }

    /** Back to the start; the checked backup's key is wiped. */
    fun cancel() {
        restore.discard()
        step = RestoreStep.Idle
    }

    fun run(mode: RestoreMode) {
        if (step !is RestoreStep.Ready) return
        step = RestoreStep.Running
        guarded {
            step = when (val r = restore.run(mode)) {
                is Restore.Result.Done -> RestoreStep.Done(r.report)
                Restore.Result.Interrupted -> RestoreStep.Interrupted
                is Restore.Result.Failed -> RestoreStep.Failed(r.failure)
                Restore.Result.NotOpened -> RestoreStep.Idle
            }
        }
    }

    private fun open(secret: BackupSecret, release: () -> Unit) {
        val asked = step as? RestoreStep.AskSecret ?: return release()
        step = RestoreStep.Checking
        guarded {
            try {
                step = when (val r = restore.open(asked.uri, secret)) {
                    is Restore.OpenResult.Ready -> RestoreStep.Ready(r.summary, r.diaryEmpty)
                    else -> asked.copy(error = r, typo = false)
                }
            } finally {
                release()
            }
        }
    }

    /** Boundary of a UI action: an unexpected error is reported, never a crash; nothing was changed by it. */
    private fun guarded(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the screen: any other failure shows the failed step, never a crash.
            restore.discard()
            step = RestoreStep.Failed(null)
        }
    }

    override fun onCleared() {
        restore.discard()
    }
}
