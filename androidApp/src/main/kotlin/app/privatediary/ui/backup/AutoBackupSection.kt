package app.privatediary.ui.backup

import androidx.compose.ui.platform.LocalContext
import app.privatediary.ui.components.openPicker
import app.privatediary.domain.PickerGate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.AutoBackupConfig
import app.privatediary.domain.AutoBackupError
import app.privatediary.domain.AutoBackupPeriod
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.clearSecret
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Backup tự động" (SPEC 7.3, phase 4b-4): the folder, the period, how many to keep, the last run and its error.
 * Turning it on asks the app password again (and the recovery key once if needed), then the folder.
 */
@Composable
internal fun AutoBackupSection(vm: AutoBackupViewModel, gate: PickerGate? = null) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        gate?.delivered()
        vm.folderPicked(uri?.toString())
    }
    if (vm.failed) ErrorText(stringResource(R.string.auto_failed), UiTags.AUTO_BACKUP_ERROR)
    when (val step = vm.step) {
        AutoStep.Status -> vm.status?.let { Status(vm, it) }
        AutoStep.Busy -> CircularProgressIndicator()
        is AutoStep.AskPassword -> PasswordStep(vm, step)
        is AutoStep.NeedRecoveryKey -> RecoveryStep(vm, step)
        is AutoStep.PickFolder -> {
            Text(stringResource(R.string.auto_pick_hint))
            Button(
                onClick = {
                    gate?.expect(PickerGate.Kind.OPEN) {}
                    pick.openPicker(context, null) { gate?.delivered() }
                },
                modifier = Modifier.fillMaxWidth().testTag(UiTags.AUTO_BACKUP_PICK),
            ) { Text(stringResource(R.string.auto_pick)) }
            CancelButton(vm::cancel)
        }
    }
}

@Composable
private fun Status(vm: AutoBackupViewModel, status: AutoBackupSetup.Status) {
    val config = status.config
    if (config == null) {
        Text(stringResource(R.string.auto_hint))
    } else {
        Text(stringResource(R.string.auto_on, status.folderName ?: "?"), Modifier.testTag(UiTags.AUTO_BACKUP_ON))
        Text(
            status.lastAuto?.let { stringResource(R.string.auto_last, dateTime(it)) }
                ?: stringResource(R.string.auto_never),
        )
        status.error?.let { (time, error) ->
            ErrorText(stringResource(errorText(error), dateTime(time)), UiTags.AUTO_BACKUP_RUN_ERROR)
        }
    }
    Choices(vm)
    if (config == null) {
        Button(onClick = vm::startEnable, modifier = Modifier.fillMaxWidth().testTag(UiTags.AUTO_BACKUP_ENABLE)) {
            Text(stringResource(R.string.auto_enable))
        }
    } else {
        OutlinedButton(
            onClick = vm::disable,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.AUTO_BACKUP_DISABLE),
        ) { Text(stringResource(R.string.auto_disable)) }
    }
}

@Composable
private fun Choices(vm: AutoBackupViewModel) {
    Row {
        for (period in AutoBackupPeriod.entries) {
            FilterChip(
                selected = vm.period == period,
                onClick = { vm.choose(period = period) },
                label = { Text(stringResource(periodText(period))) },
            )
        }
    }
    Text(stringResource(R.string.auto_keep))
    Row {
        for (keep in AutoBackupConfig.KEEP_CHOICES) {
            FilterChip(
                selected = vm.keep == keep,
                onClick = { vm.choose(keep = keep) },
                label = { Text(keep.toString()) },
            )
        }
    }
}

@Composable
private fun PasswordStep(vm: AutoBackupViewModel, step: AutoStep.AskPassword) {
    val password = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.AUTO_BACKUP_KEY_ERROR) }
    Text(stringResource(R.string.auto_need_password))
    PasswordField(password, stringResource(R.string.change_old), UiTags.AUTO_BACKUP_PASSWORD)
    Button(
        onClick = {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.submitAppPassword(secret)
        },
        enabled = password.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.AUTO_BACKUP_PASSWORD_SUBMIT),
    ) { Text(stringResource(R.string.action_continue)) }
    CancelButton(vm::cancel)
}

@Composable
private fun RecoveryStep(vm: AutoBackupViewModel, step: AutoStep.NeedRecoveryKey) {
    val recovery = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.AUTO_BACKUP_KEY_ERROR) }
    Text(stringResource(R.string.backup_need_recovery_key))
    RecoveryKeyField(recovery, stringResource(R.string.recovery_key), UiTags.AUTO_BACKUP_RECOVERY_KEY)
    Button(
        onClick = {
            val typed = recovery.text.toString()
            recovery.clearSecret()
            vm.submitRecoveryKey(typed)
        },
        enabled = recovery.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.action_continue)) }
    CancelButton(vm::cancel)
}

private fun periodText(period: AutoBackupPeriod): Int = when (period) {
    AutoBackupPeriod.DAILY -> R.string.auto_daily
    AutoBackupPeriod.WEEKLY -> R.string.auto_weekly
}

private fun errorText(error: AutoBackupError): Int = when (error) {
    AutoBackupError.KEYS_NEEDED -> R.string.auto_error_keys
    AutoBackupError.FOLDER -> R.string.auto_error_folder
    AutoBackupError.FAILED -> R.string.auto_error_failed
    AutoBackupError.CONTENT -> R.string.auto_error_content
    AutoBackupError.INTERRUPTED -> R.string.auto_error_interrupted
}

/** A time for the user, in the phone's zone and locale format. */
internal fun dateTime(millis: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
