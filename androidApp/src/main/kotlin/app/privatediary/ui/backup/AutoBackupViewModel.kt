package app.privatediary.ui.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.AutoBackupConfig
import app.privatediary.domain.AutoBackupPeriod
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where turning the automatic backup on is (SPEC 7.3). No password or key is ever held here (SPEC 6.6). */
sealed interface AutoStep {
    data object Status : AutoStep

    data object Busy : AutoStep

    /** The app password, typed again to turn it on (counted, SPEC 4.2). */
    data class AskPassword(val error: KeyError? = null) : AutoStep

    data class NeedRecoveryKey(val proof: Reauthenticated, val error: KeyError? = null) : AutoStep

    data class PickFolder(val proof: Reauthenticated) : AutoStep
}

class AutoBackupViewModel(
    private val setup: AutoBackupSetup,
    private val manual: ManualBackup,
    private val unlock: UnlockInteractor,
    private val keeper: KekCopyKeeper,
) : ViewModel() {
    var status by mutableStateOf<AutoBackupSetup.Status?>(null)
        private set
    var step by mutableStateOf<AutoStep>(AutoStep.Status)
        private set

    /** Something failed unexpectedly (shown once). */
    var failed by mutableStateOf(false)
        private set

    /** The choices for turning it on; changed in place once it is on. */
    var period by mutableStateOf(AutoBackupPeriod.DAILY)
        private set
    var keep by mutableStateOf(AutoBackupConfig.DEFAULT_KEEP)
        private set

    init {
        guarded { refresh() }
    }

    fun startEnable() {
        if (step == AutoStep.Status) step = AutoStep.AskPassword()
    }

    fun cancel() {
        step = AutoStep.Status
    }

    fun submitAppPassword(password: Password) {
        val asked = step as? AutoStep.AskPassword ?: return password.close()
        step = AutoStep.Busy
        guarded {
            when (val r = password.use { unlock.keepPassCopy(it) }) {
                is UnlockInteractor.PasswordResult.Verified -> afterPassword(r.proof)
                else -> step = asked.copy(error = keyErrorOf(r))
            }
        }
    }

    fun submitRecoveryKey(typed: CharSequence) {
        val asked = step as? AutoStep.NeedRecoveryKey ?: return
        val key = try {
            RecoveryKey.parse(typed)
        } catch (expected: CryptoException.RecoveryKeyTypo) {
            step = asked.copy(error = KeyError.RECOVERY_TYPO)
            return
        }
        step = AutoStep.Busy
        guarded {
            val ok = key.use { keeper.keepRecoveryFrom(it) }
            if (ok) afterPassword(asked.proof) else step = asked.copy(error = KeyError.RECOVERY_WRONG)
        }
    }

    /** The folder picker returned [treeUri] (null: cancelled). */
    fun folderPicked(treeUri: String?) {
        val asked = step as? AutoStep.PickFolder ?: return
        if (treeUri == null) {
            step = AutoStep.Status
            return
        }
        step = AutoStep.Busy
        guarded {
            setup.enable(treeUri, period, keep, asked.proof)
            refresh()
        }
    }

    fun choose(period: AutoBackupPeriod = this.period, keep: Int = this.keep) {
        this.period = period
        this.keep = keep
        if (status?.config != null) guarded {
            setup.change(period, keep)
            refresh()
        }
    }

    fun disable() {
        step = AutoStep.Busy
        guarded {
            setup.disable()
            refresh()
        }
    }

    private suspend fun afterPassword(proof: Reauthenticated) {
        val missing = manual.keysNeeded()
        step = when {
            missing == null -> AutoStep.PickFolder(proof)
            missing.needRecoveryKey && !missing.needPassword -> AutoStep.NeedRecoveryKey(proof)
            else -> AutoStep.Status.also { failed = true }
        }
    }

    private suspend fun refresh() {
        val s = setup.status()
        status = s
        s.config?.let {
            period = it.period
            keep = it.keep
        }
        step = AutoStep.Status
    }

    /** Boundary of a UI action: an unexpected error is reported, never a crash. */
    private fun guarded(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Boundary of the screen: any other failure shows the failed step, never a crash.
                failed = true
                step = AutoStep.Status
            }
        }
    }
}

private fun keyErrorOf(result: UnlockInteractor.PasswordResult): KeyError = when (result) {
    is UnlockInteractor.PasswordResult.LockedOut -> KeyError.LOCKED_OUT
    is UnlockInteractor.PasswordResult.Wrong ->
        if (result.lockoutMs > 0) KeyError.LOCKED_OUT else KeyError.WRONG_PASSWORD
    else -> KeyError.WRONG_PASSWORD
}
