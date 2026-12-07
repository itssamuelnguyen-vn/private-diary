package app.privatediary.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.privatediary.R
import app.privatediary.domain.Restore
import app.privatediary.domain.RestoreMode
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret

/**
 * "Khôi phục từ backup" (SPEC 7.5): pick the file, type its password or recovery key, read the summary, then Gộp or
 * Thay thế (typed "THAY THẾ"). [afterSetup]: right after a new setup (onboarding or the key-missing screen,
 * decisions E/F): the new recovery key replaces the old one on this phone, and [onDone] goes to the diary.
 */
@Composable
fun RestoreScreen(vm: RestoreViewModel, afterSetup: Boolean, onDone: () -> Unit) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        vm.picked(uri?.toString())
    }
    Screen(stringResource(R.string.restore_title), tag = UiTags.RESTORE_SCREEN) {
        if (afterSetup) Text(stringResource(R.string.restore_after_setup))
        when (val step = vm.step) {
            RestoreStep.Idle -> PickFile(afterSetup, onPick = { open.launch(arrayOf(MIME, "*/*")) }, onDone)
            is RestoreStep.AskSecret -> AskSecret(vm, step)
            RestoreStep.Checking, RestoreStep.Running -> {
                CircularProgressIndicator(Modifier.testTag(UiTags.RESTORE_BUSY))
                if (step == RestoreStep.Running) Text(stringResource(R.string.restore_running))
            }
            is RestoreStep.Ready -> Choose(vm, step)
            is RestoreStep.Done -> {
                val r = step.report
                Text(
                    stringResource(R.string.restore_done, r.added, r.replaced, r.keptLocal, r.attachments),
                    Modifier.testTag(UiTags.RESTORE_DONE),
                )
                Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_continue))
                }
            }
            is RestoreStep.Failed -> Ended(vm, failedText(step.failure))
            RestoreStep.Interrupted -> Ended(vm, R.string.restore_interrupted)
        }
    }
}

@Composable
private fun PickFile(afterSetup: Boolean, onPick: () -> Unit, onDone: () -> Unit) {
    Text(stringResource(R.string.restore_pick_hint))
    Button(onClick = onPick, modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_PICK)) {
        Text(stringResource(R.string.backup_verify))
    }
    if (afterSetup) {
        // A new phone may have nothing to restore after all: the empty diary is ready.
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_SKIP)) {
            Text(stringResource(R.string.restore_skip))
        }
    }
}

@Composable
private fun AskSecret(vm: RestoreViewModel, step: RestoreStep.AskSecret) {
    val password = remember { TextFieldState() }
    val recovery = remember { TextFieldState() }
    var withRecovery by remember { mutableStateOf(false) }
    if (step.typo) ErrorText(stringResource(R.string.recovery_typo), UiTags.RESTORE_ERROR)
    step.error?.let { ErrorText(stringResource(openErrorText(it)), UiTags.RESTORE_ERROR) }
    CheckRow(withRecovery, { withRecovery = it }, R.string.backup_verify_with_recovery, UiTags.RESTORE_WITH_RECOVERY)
    if (withRecovery) {
        RecoveryKeyField(recovery, stringResource(R.string.recovery_key), UiTags.RESTORE_KEY)
    } else {
        PasswordField(password, stringResource(R.string.backup_file_password), UiTags.RESTORE_PASSWORD)
    }
    Button(
        onClick = {
            if (withRecovery) {
                val typed = recovery.text.toString()
                recovery.clearSecret()
                vm.withRecoveryKey(typed)
            } else {
                val secret = Password.fromChars(password.text)
                password.clearSecret()
                vm.withPassword(secret)
            }
        },
        enabled = (if (withRecovery) recovery.text else password.text).isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_SUBMIT),
    ) { Text(stringResource(R.string.restore_check)) }
    CancelButton(vm::cancel)
}

@Composable
private fun Choose(vm: RestoreViewModel, step: RestoreStep.Ready) {
    Text(summaryText(step.summary, R.string.restore_summary), Modifier.testTag(UiTags.RESTORE_SUMMARY))
    if (step.diaryEmpty) {
        Button(
            onClick = { vm.run(RestoreMode.REPLACE) },
            modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_INTO_EMPTY),
        ) { Text(stringResource(R.string.restore_into_empty)) }
    } else {
        Text(stringResource(R.string.restore_merge_hint))
        Button(
            onClick = { vm.run(RestoreMode.MERGE) },
            modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_MERGE),
        ) { Text(stringResource(R.string.restore_merge)) }
        ReplaceChoice(onReplace = { vm.run(RestoreMode.REPLACE) })
    }
    CancelButton(vm::cancel)
}

@Composable
private fun ReplaceChoice(onReplace: () -> Unit) {
    val typed = remember { TextFieldState() }
    Text(stringResource(R.string.restore_replace_warning), color = MaterialTheme.colorScheme.error)
    OutlinedTextField(
        state = typed,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_REPLACE_CONFIRM),
        label = { Text(stringResource(R.string.restore_replace_label)) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
        ),
    )
    Button(
        onClick = onReplace,
        enabled = Restore.isReplaceConfirmation(typed.text.toString()),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.RESTORE_REPLACE),
    ) { Text(stringResource(R.string.restore_replace)) }
}

@Composable
private fun Ended(vm: RestoreViewModel, text: Int) {
    ErrorText(stringResource(text), UiTags.RESTORE_ERROR)
    OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.restore_again))
    }
}

private fun openErrorText(result: Restore.OpenResult): Int = when (result) {
    is Restore.OpenResult.LockedOut -> R.string.backup_locked_out
    Restore.OpenResult.NewerVersion -> R.string.backup_verify_newer
    Restore.OpenResult.Damaged -> R.string.backup_verify_damaged
    Restore.OpenResult.Unreadable -> R.string.backup_verify_unreadable
    else -> R.string.backup_verify_wrong
}

private fun failedText(failure: Restore.Failure?): Int = when (failure) {
    Restore.Failure.DAMAGED -> R.string.restore_failed_damaged
    Restore.Failure.UNREADABLE -> R.string.restore_failed_unreadable
    Restore.Failure.STORAGE, null -> R.string.restore_failed_storage
}
