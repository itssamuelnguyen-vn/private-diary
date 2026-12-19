package app.privatediary.ui.backup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.VerifyBackup
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.rememberSecretFieldState

/* "Kiểm tra file backup" (SPEC 7.4): the file's own password or recovery key, cleared as soon as it is submitted. */

@Composable
internal fun VerifySection(vm: VerifyBackupViewModel, onPick: () -> Unit) {
    when (val step = vm.checkFile) {
        VerifyStep.Idle, is VerifyStep.Result, VerifyStep.RecoveryTypo -> {
            if (step is VerifyStep.Result) VerifyResult(step.result)
            if (step == VerifyStep.RecoveryTypo) {
                ErrorText(stringResource(R.string.recovery_typo), UiTags.BACKUP_VERIFY_ERROR)
            }
            OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_VERIFY)) {
                Text(stringResource(R.string.backup_verify))
            }
        }
        VerifyStep.Running -> CircularProgressIndicator()
        is VerifyStep.AskSecret -> {
            VerifySecret(vm)
            CancelButton(vm::cancel)
        }
    }
}

@Composable
private fun VerifySecret(vm: VerifyBackupViewModel) {
    val password = rememberSecretFieldState()
    val recovery = rememberSecretFieldState()
    // Saved (a yes/no, no secret) so a rotation keeps the field the user was typing in (review of the P1 fix, F3).
    var withRecovery by rememberSaveable { mutableStateOf(false) }
    CheckRow(withRecovery, { withRecovery = it }, R.string.backup_verify_with_recovery, UiTags.BACKUP_VERIFY_RECOVERY)
    if (withRecovery) {
        RecoveryKeyField(recovery, stringResource(R.string.recovery_key), UiTags.BACKUP_VERIFY_KEY)
    } else {
        PasswordField(password, stringResource(R.string.backup_file_password), UiTags.BACKUP_VERIFY_PASSWORD)
    }
    Button(
        onClick = {
            if (withRecovery) {
                val typed = recovery.text.toString()
                recovery.clearSecret()
                vm.verifyWithRecoveryKey(typed)
            } else {
                val secret = Password.fromChars(password.text)
                password.clearSecret()
                vm.verifyWithPassword(secret)
            }
        },
        enabled = (if (withRecovery) recovery.text else password.text).isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_VERIFY_SUBMIT),
    ) { Text(stringResource(R.string.backup_verify_run)) }
}

@Composable
private fun VerifyResult(result: VerifyBackup.Result) {
    when (result) {
        is VerifyBackup.Result.Ok ->
            Text(summaryText(result.summary, R.string.backup_verify_ok), Modifier.testTag(UiTags.BACKUP_VERIFY_OK))
        VerifyBackup.Result.WrongSecret -> VerifyError(R.string.backup_verify_wrong)
        is VerifyBackup.Result.LockedOut -> VerifyError(R.string.backup_locked_out)
        VerifyBackup.Result.NewerVersion -> VerifyError(R.string.backup_verify_newer)
        VerifyBackup.Result.Damaged -> VerifyError(R.string.backup_verify_damaged)
        VerifyBackup.Result.Unreadable -> VerifyError(R.string.backup_verify_unreadable)
    }
}

@Composable
private fun VerifyError(text: Int) = ErrorText(stringResource(text), UiTags.BACKUP_VERIFY_ERROR)
