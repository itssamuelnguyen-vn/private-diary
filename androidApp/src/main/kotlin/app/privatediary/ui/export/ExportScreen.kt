package app.privatediary.ui.export

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.ExportMarkdown.Leftover
import app.privatediary.domain.PickerGate
import app.privatediary.security.SecureAlertDialog
import app.privatediary.security.SessionState
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.components.Screen
import app.privatediary.ui.onboarding.KeepScreenOn
import app.privatediary.ui.settings.PasswordCheck
import app.privatediary.ui.settings.ReauthViewModel
import app.privatediary.ui.theme.Diary

/**
 * "Export as Markdown" (SPEC 4.5, 4.15): what is written and that nothing protects it, the password, one last question,
 * then the place to save. The screen stays on while it writes: a lock would stop the export.
 */
@Composable
fun ExportScreen(vm: ExportViewModel, reauth: ReauthViewModel, onBack: () -> Unit) {
    val title = if (vm.wholeDiary) R.string.export_title else R.string.export_one_title
    Screen(stringResource(title), tag = UiTags.EXPORT_SCREEN, onBack = onBack) {
        PickerLockNotice()
        when (val step = vm.step) {
            ExportStep.Start, is ExportStep.Confirm -> {
                NoticeBox(stringResource(R.string.export_warning), NoticeKind.WARNING)
                Text(stringResource(if (vm.wholeDiary) R.string.export_what else R.string.export_one_what))
                PasswordCheck(reauth, stringResource(R.string.export_continue), danger = true, vm::verified)
                if (step is ExportStep.Confirm) LastQuestion(vm)
            }
            is ExportStep.Pick -> PickPlace(vm)
            ExportStep.Running -> Running(vm)
            ExportStep.Stopping -> {
                CircularProgressIndicator(Modifier.testTag(UiTags.EXPORT_STOPPING))
                Text(stringResource(R.string.export_stopping))
            }
            is ExportStep.Done -> Finished(step, onBack)
            is ExportStep.Failed -> NotDone(vm, leftText(step.name, step.left))
            ExportStep.Unreadable -> NotDone(vm, stringResource(R.string.action_failed))
        }
    }
}

@Composable
private fun NotDone(vm: ExportViewModel, text: String) {
    NoticeBox(text, NoticeKind.WARNING, tag = UiTags.EXPORT_FAILED)
    OutlinedButton(vm::cancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.export_again)) }
}

/** What became of the file [name] of an export that did not finish. */
@Composable
private fun leftText(name: String?, left: Leftover): String {
    val text = when (left) {
        Leftover.NOTHING -> R.string.export_failed
        Leftover.UNTOUCHED -> R.string.export_failed_untouched
        Leftover.UNFINISHED -> R.string.export_failed_left
        Leftover.MISSING -> R.string.export_failed_missing
    }
    return stringResource(text, name ?: stringResource(R.string.backup_unknown_name))
}

@Composable
private fun LastQuestion(vm: ExportViewModel) {
    SecureAlertDialog(
        onDismissRequest = vm::cancel,
        confirmButton = {
            TextButton(vm::confirmed, Modifier.testTag(UiTags.DIALOG_CONFIRM)) {
                Text(stringResource(R.string.export_confirm), color = Diary.colors.danger)
            }
        },
        dismissButton = { TextButton(vm::cancel) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.export_ask_title)) },
        text = { Text(stringResource(R.string.export_ask)) },
    )
}

/** Opens the picker of Android by itself, once; the button opens it again if it could not. */
@Composable
private fun PickPlace(vm: ExportViewModel) {
    val pickers = LocalAppPickers.current
    val open = {
        if (pickers != null && pickers.gate.expect(PickerGate.Kind.CREATE, vm::picked)) {
            pickers.save(vm.kind, vm.suggestedName)
        }
    }
    LaunchedEffect(vm) { open() }
    Text(stringResource(R.string.export_pick))
    Button(open, Modifier.fillMaxWidth().testTag(UiTags.EXPORT_PICK)) { Text(stringResource(R.string.backup_pick)) }
    OutlinedButton(vm::cancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
}

@Composable
private fun ColumnScope.Running(vm: ExportViewModel) {
    KeepScreenOn()
    CircularProgressIndicator(Modifier.testTag(UiTags.EXPORT_BUSY))
    Text(stringResource(R.string.export_running))
    OutlinedButton(vm::cancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
}

@Composable
private fun Finished(step: ExportStep.Done, onBack: () -> Unit) {
    val r = step.report
    Text(
        stringResource(
            R.string.export_done,
            pluralStringResource(R.plurals.count_entries, r.entries, r.entries),
            pluralStringResource(R.plurals.count_photos, r.photos, r.photos),
        ),
        modifier = Modifier.testTag(UiTags.EXPORT_DONE),
    )
    if (r.lostPhotos > 0) {
        NoticeBox(
            pluralStringResource(R.plurals.export_lost_photos, r.lostPhotos, r.lostPhotos),
            NoticeKind.WARNING,
            tag = UiTags.EXPORT_LOST,
        )
    }
    NoticeBox(stringResource(R.string.export_done_advice), NoticeKind.NOTE)
    Button(onBack, Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_understood)) }
}

/** After each unlock: an export that was cut short is cleaned up, and told once. */
@Composable
internal fun ExportInterruptedNotice(export: ExportMarkdown, state: SessionState, ready: Boolean) {
    LaunchedEffect(state) { if (state == SessionState.Unlocked && ready) export.cleanUpInterrupted() }
    val left by export.interrupted.collectAsState()
    val told = left ?: return
    if (state != SessionState.Unlocked) return
    SecureAlertDialog(
        onDismissRequest = export::forgetInterrupted,
        confirmButton = {
            TextButton(export::forgetInterrupted, Modifier.testTag(UiTags.DIALOG_CONFIRM)) {
                Text(stringResource(R.string.action_understood))
            }
        },
        title = { Text(stringResource(R.string.export_interrupted_title)) },
        text = { Text(leftText(told.name, told.left)) },
    )
}
