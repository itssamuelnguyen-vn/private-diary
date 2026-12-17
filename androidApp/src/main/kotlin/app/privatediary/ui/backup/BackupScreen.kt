package app.privatediary.ui.backup

import androidx.core.text.BidiFormatter
import androidx.compose.ui.platform.LocalContext
import app.privatediary.domain.BackupProblem
import app.privatediary.ui.components.openPicker
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.domain.PickerGate
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.components.SectionCard
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.DateLabels
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import app.privatediary.ui.components.SaveKind
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.newPasswordForm

/**
 * Backup & restore (SPEC 4.13, 7.3, 7.4; phase 4b-2: manual backup and "check a backup file"). Every password and
 * recovery key field is cleared as soon as it is submitted and never kept in the ViewModel (SPEC 6.6).
 */
@Composable
fun BackupScreen(
    vm: BackupViewModel,
    verifyVm: VerifyBackupViewModel,
    autoVm: AutoBackupViewModel,
    policy: PasswordPolicy,
    onRestore: () -> Unit,
    onBack: () -> Unit,
) {
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME)) { uri ->
        vm.picked(uri?.toString())
    }
    val context = LocalContext.current
    val pickers = LocalAppPickers.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickers?.gate?.delivered()
        verifyVm.verifyPicked(uri?.toString())
    }
    Screen(stringResource(R.string.backup_title), tag = UiTags.BACKUP_SCREEN, onBack = onBack) {
        PickerLockNotice()
        vm.interruptedEarlier?.let {
            val text = when {
                it.unsure -> R.string.backup_interrupted_unsure
                it.untouched -> R.string.backup_interrupted_untouched
                it.deleted -> R.string.backup_interrupted_deleted
                else -> R.string.backup_interrupted_kept
            }
            NoticeBox(stringResource(text, fileName(it.name)), NoticeKind.WARNING, tag = UiTags.BACKUP_INTERRUPTED)
        }
        SectionCard(stringResource(R.string.backup_create_title)) {
            CreateSection(vm, policy, onPick = {
                if (pickers != null) {
                    val launch = pickers.gate.expect(PickerGate.Kind.CREATE, vm::picked)
                    if (launch) pickers.save(SaveKind.BACKUP, vm.suggestedName())
                } else {
                    create.openPicker(context, vm.suggestedName())
                }
            })
        }
        SectionCard(stringResource(R.string.auto_title)) { AutoBackupSection(autoVm, pickers?.gate) }
        SectionCard(stringResource(R.string.backup_verify_title)) {
            VerifySection(verifyVm, onPick = {
                pickers?.gate?.expect(PickerGate.Kind.OPEN) {}
                open.openPicker(context, arrayOf(BACKUP_MIME, "*/*")) { pickers?.gate?.delivered() }
            })
        }
        SettingsItem(DiaryIcons.Backup, stringResource(R.string.backup_restore), UiTags.BACKUP_RESTORE, onRestore)
        NoticeBox(stringResource(R.string.backup_advice), NoticeKind.NOTE)
    }
}

@Composable
private fun CreateSection(vm: BackupViewModel, policy: PasswordPolicy, onPick: () -> Unit) {
    when (val step = vm.create) {
        CreateStep.Idle, is CreateStep.Done, is CreateStep.Failed, is CreateStep.Interrupted, CreateStep.Error -> {
            CreateResult(step)
            CheckRow(vm.separate, { vm.separate = it }, R.string.backup_separate_password, UiTags.BACKUP_SEPARATE)
            CheckRow(vm.randomName, { vm.randomName = it }, R.string.backup_random_name, UiTags.BACKUP_RANDOM_NAME)
            Button(
                onClick = vm::start,
                enabled = vm.ready,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_CREATE),
            ) { Text(stringResource(R.string.backup_create)) }
        }
        CreateStep.Checking, CreateStep.Running -> CircularProgressIndicator(Modifier.testTag(UiTags.BACKUP_BUSY))
        is CreateStep.AskPassword -> AskPassword(vm, step)
        is CreateStep.NeedRecoveryKey -> NeedRecoveryKey(vm, step)
        is CreateStep.Pick -> {
            Text(stringResource(R.string.backup_pick_hint))
            Button(onClick = onPick, modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_PICK)) {
                Text(stringResource(R.string.backup_pick))
            }
            CancelButton(vm::cancel)
        }
        is CreateStep.SeparatePassword -> SeparatePassword(vm, policy)
    }
}

@Composable
internal fun CancelButton(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.action_cancel))
    }
}

@Composable
private fun fileName(name: String?): String = name ?: stringResource(R.string.backup_unknown_name)

/** What the user can fix, when that is why the backup failed (SPEC 7.1). */
@Composable
private fun ProblemText(problem: BackupProblem) {
    val text = when (problem) {
        BackupProblem.Unknown -> return
        BackupProblem.TooLarge -> stringResource(R.string.backup_problem_too_large)
        is BackupProblem.LongTag -> stringResource(R.string.backup_problem_long_tag, shown(problem.name))
        is BackupProblem.DamagedPhoto -> stringResource(
            R.string.backup_problem_photo,
            problem.day,
            if (problem.title.isBlank()) stringResource(R.string.backup_problem_untitled) else shown(problem.title),
        )
    }
    ErrorText(text, UiTags.BACKUP_PROBLEM)
}

/**
 * A name of the diary inside a sentence: its start only (whole characters, never half an emoji), isolated so that a
 * right-to-left mark in it cannot turn the rest of the sentence around.
 */
private fun shown(text: String): String {
    val count = text.codePointCount(0, text.length)
    val start = if (count <= SHOWN_CHARS) text else text.substring(0, text.offsetByCodePoints(0, SHOWN_CHARS)) + "…"
    return BidiFormatter.getInstance().unicodeWrap(start)
}

/** How much of a tag name or a title is shown. */
private const val SHOWN_CHARS = 40

@Composable
private fun CreateResult(step: CreateStep) {
    when (step) {
        is CreateStep.Done ->
            Text(summaryText(step.summary, R.string.backup_done), Modifier.testTag(UiTags.BACKUP_DONE))
        is CreateStep.Failed -> {
            ErrorText(
                stringResource(
                    when {
                        step.untouched -> R.string.backup_failed_untouched
                        step.deleted -> R.string.backup_failed_deleted
                        else -> R.string.backup_failed_kept
                    },
                    fileName(step.name),
                ),
                UiTags.BACKUP_ERROR,
            )
            ProblemText(step.problem)
        }
        is CreateStep.Interrupted -> ErrorText(
            stringResource(
                when {
                    step.untouched -> R.string.backup_interrupted_now_untouched
                    step.deleted -> R.string.backup_interrupted_now
                    else -> R.string.backup_interrupted_now_kept
                },
                fileName(step.name),
            ),
            UiTags.BACKUP_ERROR,
        )
        CreateStep.Error -> ErrorText(stringResource(R.string.backup_failed_nofile), UiTags.BACKUP_ERROR)
        else -> Unit
    }
}

@Composable
private fun AskPassword(vm: BackupViewModel, step: CreateStep.AskPassword) {
    val password = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.BACKUP_KEY_ERROR) }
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
    CancelButton(vm::cancel)
}

@Composable
private fun NeedRecoveryKey(vm: BackupViewModel, step: CreateStep.NeedRecoveryKey) {
    val recovery = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(keyErrorText(it)), UiTags.BACKUP_KEY_ERROR) }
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
    CancelButton(vm::cancel)
}

@Composable
private fun SeparatePassword(vm: BackupViewModel, policy: PasswordPolicy) {
    val password = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    Text(stringResource(R.string.backup_separate_hint))
    val valid = newPasswordForm(password, repeat, policy, enabled = true)
    Button(
        onClick = {
            val backupSecret = Password.fromChars(password.text)
            password.clearSecret()
            repeat.clearSecret()
            vm.submitSeparate(backupSecret)
        },
        enabled = valid,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.BACKUP_SEPARATE_SUBMIT),
    ) { Text(stringResource(R.string.backup_create)) }
    CancelButton(vm::cancelSeparate)
}

internal fun keyErrorText(error: KeyError): Int = when (error) {
    KeyError.WRONG_PASSWORD -> R.string.lock_wrong_password
    KeyError.LOCKED_OUT -> R.string.backup_locked_out
    KeyError.RECOVERY_TYPO -> R.string.recovery_typo
    KeyError.RECOVERY_WRONG -> R.string.recovery_wrong
}

/** MIME type of a backup file, for the pickers. */
const val BACKUP_MIME = "application/octet-stream"
