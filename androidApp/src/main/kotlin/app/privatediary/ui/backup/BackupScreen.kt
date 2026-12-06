package app.privatediary.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.PasswordPolicy
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.newPasswordForm

/**
 * Backup & restore (SPEC 4.13, 7.3, 7.4; phase 4b-2: manual backup and "check a backup file"). Every password and
 * recovery key field is cleared as soon as it is submitted and never kept in the ViewModel (SPEC 6.6).
 */
@Composable
fun BackupScreen(vm: BackupViewModel, verifyVm: VerifyBackupViewModel, policy: PasswordPolicy) {
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        vm.picked(uri?.toString())
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        verifyVm.verifyPicked(uri?.toString())
    }
    Screen(stringResource(R.string.backup_title), tag = UiTags.BACKUP_SCREEN) {
        vm.interruptedEarlier?.let {
            val text = if (it.deleted) R.string.backup_interrupted_deleted else R.string.backup_interrupted_kept
            ErrorText(stringResource(text), UiTags.BACKUP_INTERRUPTED)
        }
        Text(stringResource(R.string.backup_advice))
        CreateSection(vm, policy, onPick = { create.launch(vm.suggestedName()) })
        HorizontalDivider()
        VerifySection(verifyVm, onPick = { open.launch(arrayOf(MIME, "*/*")) })
    }
}

@Composable
private fun CreateSection(vm: BackupViewModel, policy: PasswordPolicy, onPick: () -> Unit) {
    Text(stringResource(R.string.backup_create_title))
    when (val step = vm.create) {
        CreateStep.Idle, is CreateStep.Done, is CreateStep.Failed, CreateStep.Interrupted -> {
            CreateResult(step)
            CheckRow(vm.separate, { vm.separate = it }, R.string.backup_separate_password, UiTags.BACKUP_SEPARATE)
            CheckRow(vm.randomName, { vm.randomName = it }, R.string.backup_random_name, UiTags.BACKUP_RANDOM_NAME)
            Button(onClick = vm::start, modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_CREATE)) {
                Text(stringResource(R.string.backup_create))
            }
        }
        CreateStep.Checking, CreateStep.Running -> CircularProgressIndicator(Modifier.testTag(UiTags.BACKUP_BUSY))
        is CreateStep.NeedKeys -> NeedKeys(vm, step)
        CreateStep.Pick -> {
            Text(stringResource(R.string.backup_pick_hint))
            Button(onClick = onPick, modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_PICK)) {
                Text(stringResource(R.string.backup_pick))
            }
        }
        is CreateStep.SeparatePassword -> SeparatePassword(vm, policy, step)
    }
}

@Composable
private fun CreateResult(step: CreateStep) {
    when (step) {
        is CreateStep.Done ->
            Text(summaryText(step.summary, R.string.backup_done), Modifier.testTag(UiTags.BACKUP_DONE))
        is CreateStep.Failed -> ErrorText(
            stringResource(if (step.deleted) R.string.backup_failed_deleted else R.string.backup_failed_kept),
            UiTags.BACKUP_ERROR,
        )
        CreateStep.Interrupted -> ErrorText(stringResource(R.string.backup_interrupted_now), UiTags.BACKUP_ERROR)
        else -> Unit
    }
}

@Composable
private fun NeedKeys(vm: BackupViewModel, step: CreateStep.NeedKeys) {
    val password = remember { TextFieldState() }
    val recovery = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.BACKUP_KEY_ERROR) }
    if (step.password) {
        Text(stringResource(R.string.backup_need_password))
        PasswordField(password, stringResource(R.string.change_old), UiTags.BACKUP_APP_PASSWORD)
        Button(
            onClick = {
                val secret = Password.fromChars(password.text)
                password.clearSecret()
                vm.submitAppPassword(secret)
            },
            enabled = password.text.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_APP_PASSWORD_SUBMIT),
        ) { Text(stringResource(R.string.action_continue)) }
    } else if (step.recoveryKey) {
        Text(stringResource(R.string.backup_need_recovery_key))
        RecoveryKeyField(recovery, stringResource(R.string.recovery_key), UiTags.BACKUP_RECOVERY_KEY)
        Button(
            onClick = {
                val typed = recovery.text.toString()
                recovery.clearSecret()
                vm.submitRecoveryKey(typed)
            },
            enabled = recovery.text.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_RECOVERY_SUBMIT),
        ) { Text(stringResource(R.string.action_continue)) }
    }
}

@Composable
private fun SeparatePassword(vm: BackupViewModel, policy: PasswordPolicy, step: CreateStep.SeparatePassword) {
    val app = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    Text(stringResource(R.string.backup_separate_hint))
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.BACKUP_KEY_ERROR) }
    PasswordField(app, stringResource(R.string.change_old), UiTags.BACKUP_APP_PASSWORD)
    val valid = newPasswordForm(password, repeat, policy, enabled = true)
    Button(
        onClick = {
            val appSecret = Password.fromChars(app.text)
            val backupSecret = Password.fromChars(password.text)
            app.clearSecret()
            password.clearSecret()
            repeat.clearSecret()
            vm.submitSeparate(appSecret, backupSecret)
        },
        enabled = valid && app.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_SEPARATE_SUBMIT),
    ) { Text(stringResource(R.string.backup_create)) }
    OutlinedButton(onClick = vm::cancelSeparate, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.action_cancel))
    }
}

@Composable
internal fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: Int, tag: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, modifier = Modifier.testTag(tag))
        Text(stringResource(label))
    }
}

@Composable
internal fun summaryText(summary: BackupSummary, format: Int): String = stringResource(
    format,
    summary.entries,
    summary.attachments,
    summary.firstDate ?: "-",
    summary.lastDate ?: "-",
)

private fun keyErrorText(error: KeyError): Int = when (error) {
    KeyError.WRONG_PASSWORD -> R.string.lock_wrong_password
    KeyError.LOCKED_OUT -> R.string.backup_locked_out
    KeyError.RECOVERY_TYPO -> R.string.recovery_typo
    KeyError.RECOVERY_WRONG -> R.string.recovery_wrong
}

internal const val MIME = "application/octet-stream"
