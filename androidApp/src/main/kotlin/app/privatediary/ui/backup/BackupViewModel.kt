package app.privatediary.ui.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.BackupKeks
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.VerifyBackup
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/** Where the "create a backup" flow is (SPEC 7.3). No password or key is ever held here (SPEC 6.6). */
sealed interface CreateStep {
    data object Idle : CreateStep

    data object Checking : CreateStep

    /** Type these first: the kept copies are missing or stale. [error] after a wrong or mistyped entry. */
    data class NeedKeys(val password: Boolean, val recoveryKey: Boolean, val error: KeyError? = null) : CreateStep

    /** The keys are ready: the user picks where to save. */
    data object Pick : CreateStep

    /** Separate backup password: the document [uri] is picked; the app password and the new one are asked. */
    data class SeparatePassword(val uri: String, val error: KeyError? = null) : CreateStep

    data object Running : CreateStep

    class Done(val summary: BackupSummary) : CreateStep

    data class Failed(val deleted: Boolean) : CreateStep

    data object Interrupted : CreateStep
}

enum class KeyError { WRONG_PASSWORD, LOCKED_OUT, RECOVERY_TYPO, RECOVERY_WRONG }

sealed interface VerifyStep {
    data object Idle : VerifyStep

    /** The file [uri] is picked: its password or recovery key is asked. */
    data class AskSecret(val uri: String) : VerifyStep

    data object Running : VerifyStep

    data class Result(val result: VerifyBackup.Result) : VerifyStep

    data object RecoveryTypo : VerifyStep
}

class BackupViewModel(
    private val manual: ManualBackup,
    private val unlock: UnlockInteractor,
    private val keeper: KekCopyKeeper,
) : ViewModel() {
    var create by mutableStateOf<CreateStep>(CreateStep.Idle)
        private set

    /** A backup left unfinished earlier (killed or locked), reported once. */
    var interruptedEarlier by mutableStateOf<ManualBackup.Interrupted?>(null)
        private set

    var separate by mutableStateOf(false)
    var randomName by mutableStateOf(false)

    init {
        viewModelScope.launch { interruptedEarlier = manual.takeInterrupted() }
    }

    /** Checks the kept KEKs, then lets the user pick a document. */
    fun start() {
        create = CreateStep.Checking
        viewModelScope.launch {
            create = manual.keysNeeded()?.let { CreateStep.NeedKeys(it.needPassword, it.needRecoveryKey) }
                ?: CreateStep.Pick
        }
    }

    /** The app password, typed because the copy of KEK_pass is missing or stale (counted, SPEC 4.2). */
    fun submitAppPassword(password: Password) {
        val asked = create as? CreateStep.NeedKeys ?: return password.close()
        create = CreateStep.Checking
        viewModelScope.launch {
            when (val r = password.use { unlock.keepPassCopy(it) }) {
                UnlockInteractor.PasswordResult.Success -> start()
                else -> create = asked.copy(error = passwordErrorOf(r))
            }
        }
    }

    /** The recovery key, typed once on a device set up before phase 4b (SPEC 7.3). */
    fun submitRecoveryKey(typed: CharSequence) {
        val asked = create as? CreateStep.NeedKeys ?: return
        val key = try {
            RecoveryKey.parse(typed)
        } catch (expected: CryptoException.RecoveryKeyTypo) {
            create = asked.copy(error = KeyError.RECOVERY_TYPO)
            return
        }
        create = CreateStep.Checking
        viewModelScope.launch {
            val ok = key.use { keeper.keepRecoveryFrom(it) }
            if (ok) start() else create = asked.copy(error = KeyError.RECOVERY_WRONG)
        }
    }

    /** The picker returned [uri] (null: cancelled; the picker created nothing). */
    fun picked(uri: String?) {
        if (uri == null) {
            create = CreateStep.Idle
            return
        }
        if (separate) {
            create = CreateStep.SeparatePassword(uri)
            viewModelScope.launch { manual.claim(uri) }
        } else {
            startBackup(uri)
        }
    }

    /** Separate backup password: the app password first (counted), then the backup runs with [backupPassword]. */
    fun submitSeparate(appPassword: Password, backupPassword: Password) {
        val asked = create as? CreateStep.SeparatePassword ?: run {
            appPassword.close()
            backupPassword.close()
            return
        }
        create = CreateStep.Running
        viewModelScope.launch {
            backupPassword.use { backup ->
                when (val r = appPassword.use { unlock.reauthenticate(it) }) {
                    is UnlockInteractor.PasswordResult.Verified -> backUp(asked.uri, backup, r.proof)
                    else -> create = asked.copy(error = passwordErrorOf(r))
                }
            }
        }
    }

    /** The user gave up after picking: the document is deleted. */
    fun cancelSeparate() {
        val asked = create as? CreateStep.SeparatePassword ?: return
        create = CreateStep.Idle
        viewModelScope.launch { manual.abandon(asked.uri) }
    }

    /** SPEC 7.2: `PrivateDiary-YYYYMMDD-HHmm.pdbak`, or a random name that leaks no date. */
    fun suggestedName(now: LocalDateTime = LocalDateTime.now()): String =
        if (randomName) {
            "PrivateDiary-" + java.util.UUID.randomUUID().toString().replace("-", "").take(RANDOM_NAME_CHARS) + ".pdbak"
        } else {
            "PrivateDiary-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".pdbak"
        }

    private fun startBackup(uri: String) {
        create = CreateStep.Running
        viewModelScope.launch { backUp(uri, null, null) }
    }

    /** Runs the backup in the caller's coroutine, so [backupPassword] stays open until it is done. */
    private suspend fun backUp(uri: String, backupPassword: Password?, proof: Reauthenticated?) {
        create = CreateStep.Running
        create = when (val result = manual.run(uri, backupPassword, proof)) {
            is ManualBackup.Result.Done -> CreateStep.Done(result.summary)
            is ManualBackup.Result.NeedsKeys ->
                CreateStep.NeedKeys(result.missing.needPassword, result.missing.needRecoveryKey)
            is ManualBackup.Result.Failed -> CreateStep.Failed(result.deleted)
            ManualBackup.Result.Interrupted -> CreateStep.Interrupted
        }
    }

    private companion object {
        const val RANDOM_NAME_CHARS = 12
    }
}

private fun passwordErrorOf(result: UnlockInteractor.PasswordResult): KeyError = when (result) {
    is UnlockInteractor.PasswordResult.LockedOut -> KeyError.LOCKED_OUT
    is UnlockInteractor.PasswordResult.Wrong ->
        if (result.lockoutMs > 0) KeyError.LOCKED_OUT else KeyError.WRONG_PASSWORD
    else -> KeyError.WRONG_PASSWORD
}

/** "Kiểm tra file backup" (SPEC 7.4). The file's own password or recovery key is never kept here (SPEC 6.6). */
class VerifyBackupViewModel(private val verify: VerifyBackup) : ViewModel() {
    var checkFile by mutableStateOf<VerifyStep>(VerifyStep.Idle)
        private set

    fun verifyPicked(uri: String?) {
        checkFile = if (uri == null) VerifyStep.Idle else VerifyStep.AskSecret(uri)
    }

    /** Checks the file with its own password (not counted: it is not the app's lock). */
    fun verifyWithPassword(password: Password) = runVerify(BackupSecret.WithPassword(password)) { password.close() }

    fun verifyWithRecoveryKey(typed: CharSequence) {
        val key = try {
            RecoveryKey.parse(typed)
        } catch (expected: CryptoException.RecoveryKeyTypo) {
            checkFile = VerifyStep.RecoveryTypo
            return
        }
        runVerify(BackupSecret.WithRecoveryKey(key)) { key.close() }
    }

    private fun runVerify(secret: BackupSecret, release: () -> Unit) {
        val asked = checkFile as? VerifyStep.AskSecret ?: return release()
        checkFile = VerifyStep.Running
        viewModelScope.launch {
            try {
                checkFile = VerifyStep.Result(verify.check(asked.uri, secret))
            } finally {
                release()
            }
        }
    }
}
