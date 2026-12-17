package app.privatediary.ui.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.BackupProblem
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where the "create a backup" flow is (SPEC 7.3). No password or key is ever held here (SPEC 6.6). */
sealed interface CreateStep {
    data object Idle : CreateStep

    data object Checking : CreateStep

    /** The app password, typed again before every backup (review 4b-2 #6). [error] after a wrong entry. */
    data class AskPassword(val error: KeyError? = null) : CreateStep

    /** The recovery key, once (no matching copy of KEK_rec). [proof]: the app password was just typed. */
    data class NeedRecoveryKey(val proof: Reauthenticated, val error: KeyError? = null) : CreateStep

    /** The keys are ready: the user picks where to save. */
    data class Pick(val proof: Reauthenticated) : CreateStep

    /** Separate backup password: the document [uri] ([name]) is picked; the new password is asked. */
    data class SeparatePassword(val uri: String, val name: String?, val proof: Reauthenticated) : CreateStep

    data object Running : CreateStep

    class Done(val summary: BackupSummary) : CreateStep

    /** The backup into [name] failed; its document was deleted unless [deleted] is false. */
    data class Failed(
        val name: String?,
        val deleted: Boolean,
        val untouched: Boolean = false,
        val problem: BackupProblem = BackupProblem.Unknown,
    ) : CreateStep

    /** The app locked during the backup into [name]. */
    data class Interrupted(val name: String?, val deleted: Boolean, val untouched: Boolean = false) : CreateStep

    /** Something failed before any document was picked. */
    data object Error : CreateStep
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

    /** False until the earlier backup (if any) is handled: a new one must not start before (review 4b-2 #9). */
    var ready by mutableStateOf(false)
        private set

    var separate by mutableStateOf(false)
    var randomName by mutableStateOf(false)

    init {
        launchGuarded {
            interruptedEarlier = manual.takeInterrupted()
            ready = true
        }
    }

    /** Every backup starts with the app password (counted, SPEC 4.2). */
    fun start() {
        if (ready) create = CreateStep.AskPassword()
    }

    /** Back to the start; nothing was picked yet, so nothing is left behind. */
    fun cancel() {
        if (create is CreateStep.AskPassword || create is CreateStep.NeedRecoveryKey || create is CreateStep.Pick) {
            create = CreateStep.Idle
        }
    }

    /** The app password typed again: counted; on success a fresh copy of KEK_pass is kept (SPEC 7.3). */
    fun submitAppPassword(password: Password) {
        val asked = create as? CreateStep.AskPassword ?: return password.close()
        create = CreateStep.Checking
        launchGuarded {
            when (val r = password.use { unlock.keepPassCopy(it) }) {
                is UnlockInteractor.PasswordResult.Verified -> afterPassword(r.proof)
                else -> create = asked.copy(error = passwordErrorOf(r))
            }
        }
    }

    /** The recovery key, typed once on a device set up before phase 4b (SPEC 7.3). */
    fun submitRecoveryKey(typed: CharSequence) {
        val asked = create as? CreateStep.NeedRecoveryKey ?: return
        val key = try {
            RecoveryKey.parse(typed)
        } catch (expected: CryptoException.RecoveryKeyTypo) {
            create = asked.copy(error = KeyError.RECOVERY_TYPO)
            return
        }
        create = CreateStep.Checking
        launchGuarded {
            val ok = key.use { keeper.keepRecoveryFrom(it) }
            if (ok) afterPassword(asked.proof) else create = asked.copy(error = KeyError.RECOVERY_WRONG)
        }
    }

    /** The picker returned [uri] (null: cancelled; the picker created nothing). */
    fun picked(uri: String?) {
        val asked = create as? CreateStep.Pick ?: return
        if (uri == null) {
            create = CreateStep.Idle
            return
        }
        create = CreateStep.Running
        launchGuarded(uri) {
            val name = manual.claim(uri)
            if (separate) {
                create = CreateStep.SeparatePassword(uri, name, asked.proof)
            } else {
                backUp(uri, asked.proof, null)
            }
        }
    }

    /** Separate backup password: the backup runs with [backupPassword] (and the recovery key). */
    fun submitSeparate(backupPassword: Password) {
        val asked = create as? CreateStep.SeparatePassword ?: return backupPassword.close()
        create = CreateStep.Running
        launchGuarded(asked.uri) { backupPassword.use { backUp(asked.uri, asked.proof, it) } }
    }

    /** The user gave up after picking: the document is deleted. */
    fun cancelSeparate() {
        val asked = create as? CreateStep.SeparatePassword ?: return
        create = CreateStep.Running
        launchGuarded(asked.uri) {
            manual.abandon(asked.uri)
            create = CreateStep.Idle
        }
    }

    /** SPEC 7.2: `PrivateDiary-YYYYMMDD-HHmm.pdbak`, or a random name that leaks no date. */
    fun suggestedName(now: LocalDateTime = LocalDateTime.now()): String =
        if (randomName) {
            "PrivateDiary-" + java.util.UUID.randomUUID().toString().replace("-", "").take(RANDOM_NAME_CHARS) + ".pdbak"
        } else {
            "PrivateDiary-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".pdbak"
        }

    private suspend fun afterPassword(proof: Reauthenticated) {
        val missing = manual.keysNeeded()
        create = when {
            missing == null -> CreateStep.Pick(proof)
            missing.needRecoveryKey && !missing.needPassword -> CreateStep.NeedRecoveryKey(proof)
            else -> CreateStep.Error // the copy just kept does not match: nothing more to ask
        }
    }

    /** Runs the backup in the caller's coroutine, so [backupPassword] stays open until it is done. */
    private suspend fun backUp(uri: String, proof: Reauthenticated, backupPassword: Password?) {
        create = CreateStep.Running
        create = when (val result = manual.run(uri, proof, backupPassword)) {
            is ManualBackup.Result.Done -> CreateStep.Done(result.summary)
            // A copy went stale meanwhile: the document is deleted; start again from the password.
            is ManualBackup.Result.NeedsKeys ->
                if (result.deleted) CreateStep.AskPassword() else CreateStep.Failed(null, deleted = false)
            is ManualBackup.Result.Failed ->
                CreateStep.Failed(result.name, result.deleted, result.untouched, result.problem)
            is ManualBackup.Result.Interrupted ->
                CreateStep.Interrupted(result.name, result.deleted, result.untouched)
        }
    }

    /**
     * Boundary of a UI action (review 4b-2 #4): an unexpected error is reported, never a crash, and a document already
     * picked ([uri]) is deleted.
     */
    private fun launchGuarded(uri: String? = null, block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the screen: any other failure shows the failed step, never a crash.
            create = if (uri == null) CreateStep.Error else CreateStep.Failed(null, manual.abandon(uri))
            ready = true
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

    fun cancel() {
        if (checkFile is VerifyStep.AskSecret) checkFile = VerifyStep.Idle
    }

    /** Checks the file with a password; counted when the file carries the app password's salt (SPEC 4.2). */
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
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
                // Boundary of a UI action (review 4b-2 #4): the provider or the database failed; nothing was written.
                checkFile = VerifyStep.Result(VerifyBackup.Result.Unreadable)
            } finally {
                release()
            }
        }
    }
}
