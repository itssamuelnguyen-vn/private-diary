package app.privatediary.ui.transfer

import androidx.compose.ui.platform.LocalContext
import app.privatediary.ui.components.openPicker
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.PickerGate
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.transfer.PackageItemPreview
import app.privatediary.shared.transfer.PackageSummary
import app.privatediary.ui.UiTags
import app.privatediary.ui.backup.CancelButton
import app.privatediary.ui.backup.entriesText
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.theme.Diary

/** MIME type of a transfer package for the picker; any type is offered too, since providers rarely know `.pdpkg`. */
private const val PACKAGE_MIME = "application/octet-stream"

/**
 * "Nhập gói chuyển" (SPEC 5.4, phase 5d): pick the `.pdpkg`, type the transfer password, read the list of entries
 * (from pass 1), confirm, then decide whether to delete the package file from the phone (never without asking).
 * A package another app handed over (phase 3f-2) starts at the password, and is left where it is.
 * The sender is not authenticated: the manifest's device id is never shown (SPEC 5.4, known limit).
 */
@Composable
fun ImportPackageScreen(vm: ImportPackageViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val pickers = LocalAppPickers.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickers?.gate?.delivered()
        vm.picked(uri?.toString())
    }
    Screen(stringResource(R.string.import_title), tag = UiTags.IMPORT_SCREEN, onBack = onBack) {
        PickerLockNotice()
        if (vm.ignored) {
            NoticeBox(stringResource(R.string.import_ignored), NoticeKind.WARNING, tag = UiTags.IMPORT_IGNORED)
        }
        when (val step = vm.step) {
            ImportStep.Idle -> {
                Text(stringResource(R.string.import_pick_hint), color = Diary.colors.muted)
                Button(
                    onClick = {
                        pickers?.gate?.expect(PickerGate.Kind.OPEN) {}
                        open.openPicker(context, arrayOf(PACKAGE_MIME, "*/*")) { pickers?.gate?.delivered() }
                    },
                    modifier = Modifier.fillMaxWidth().testTag(UiTags.IMPORT_PICK),
                ) { Text(stringResource(R.string.import_pick)) }
            }
            ImportStep.Checking, ImportStep.Running -> {
                CircularProgressIndicator(Modifier.testTag(UiTags.IMPORT_BUSY))
                val text = if (step == ImportStep.Running) R.string.import_running else R.string.import_checking
                Text(stringResource(text))
            }
            is ImportStep.AskPassword -> AskPassword(vm, step)
            is ImportStep.Refused -> Ended(vm, refusedText(step.why))
            is ImportStep.Ready -> Confirm(vm, step)
            is ImportStep.Done -> Done(vm, step, onBack)
            is ImportStep.Failed -> Ended(vm, failedText(step.failure))
            ImportStep.Interrupted -> Ended(vm, R.string.import_interrupted)
        }
    }
}

@Composable
private fun AskPassword(vm: ImportPackageViewModel, step: ImportStep.AskPassword) {
    val password = remember { TextFieldState() }
    step.error?.let { ErrorText(stringResource(openErrorText(it)), UiTags.IMPORT_ERROR) }
    PasswordField(password, stringResource(R.string.import_password), UiTags.IMPORT_PASSWORD)
    Button(
        onClick = {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.withPassword(secret)
        },
        enabled = password.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.IMPORT_OPEN),
    ) { Text(stringResource(R.string.import_open)) }
    CancelButton(vm::cancel)
}

@Composable
private fun Confirm(vm: ImportPackageViewModel, step: ImportStep.Ready) {
    val newCount = step.preview.count { it.itemId !in step.alreadyHere }
    Text(
        summaryText(step.summary),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.testTag(UiTags.IMPORT_SUMMARY),
    )
    if (step.alreadyHere.isNotEmpty()) {
        Text(
            pluralStringResource(R.plurals.import_already_here, step.alreadyHere.size, step.alreadyHere.size),
            color = Diary.colors.muted,
        )
    }
    PreviewList(step.preview, step.alreadyHere)
    step.spaceShort?.let {
        ErrorText(
            stringResource(R.string.import_no_space, it.neededBytes.megabytesUp(), it.availableBytes.megabytesDown()),
            UiTags.IMPORT_NO_SPACE,
        )
    }
    Button(
        onClick = vm::confirm,
        enabled = newCount > 0,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.IMPORT_CONFIRM),
    ) { Text(pluralStringResource(R.plurals.import_confirm, newCount, newCount)) }
    CancelButton(vm::cancel)
}

/** Bounded height: the screen itself scrolls; up to 10 000 lines are drawn lazily. */
@Composable
private fun PreviewList(preview: List<PackageItemPreview>, alreadyHere: Set<String>) {
    val dates = rememberDateLabels()
    val untitled = stringResource(R.string.import_untitled)
    val skipped = stringResource(R.string.import_line_skipped)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag(UiTags.IMPORT_LIST)) {
        items(preview, key = { it.itemId }) { line ->
            Column(Modifier.padding(vertical = 8.dp)) {
                val day = DateLabels.parse(line.entryDate)?.let(dates::numeric) ?: line.entryDate
                Text(
                    line.title.ifBlank { untitled },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val counts = listOfNotNull(
                    day,
                    pluralStringResource(R.plurals.import_count_tags, line.tagCount, line.tagCount)
                        .takeIf { line.tagCount > 0 },
                    pluralStringResource(R.plurals.count_photos, line.attachmentCount, line.attachmentCount)
                        .takeIf { line.attachmentCount > 0 },
                    skipped.takeIf { line.itemId in alreadyHere },
                )
                Text(
                    counts.joinToString(" · "),
                    color = Diary.colors.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Done(vm: ImportPackageViewModel, step: ImportStep.Done, onBack: () -> Unit) {
    val r = step.report
    Text(
        stringResource(
            R.string.import_done,
            entriesText(r.added),
            entriesText(r.skippedExisting),
            pluralStringResource(R.plurals.count_photos, r.attachments, r.attachments),
        ),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.testTag(UiTags.IMPORT_DONE),
    )
    when (val d = step.deletion) {
        null -> {
            // Owner's addition A: asked, never done without a yes.
            NoticeBox(
                stringResource(R.string.import_delete_question),
                NoticeKind.NOTE,
                tag = UiTags.IMPORT_DELETE_ASK,
            )
            Button(
                onClick = vm::deletePackage,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Diary.colors.danger,
                    contentColor = Diary.colors.onDanger,
                ),
                modifier = Modifier.fillMaxWidth().testTag(UiTags.IMPORT_DELETE),
            ) { Text(stringResource(R.string.import_delete)) }
            OutlinedButton(
                onClick = vm::keepPackage,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.IMPORT_KEEP),
            ) { Text(stringResource(R.string.import_keep)) }
        }
        Deletion.Deleting -> CircularProgressIndicator()
        Deletion.Deleted -> Text(stringResource(R.string.import_deleted), Modifier.testTag(UiTags.IMPORT_DELETED))
        Deletion.Elsewhere -> NoticeBox(
            stringResource(R.string.import_elsewhere),
            NoticeKind.NOTE,
            tag = UiTags.IMPORT_ELSEWHERE,
        )
        Deletion.Kept -> Text(stringResource(R.string.import_kept), color = Diary.colors.muted)
        is Deletion.NotDeleted -> NoticeBox(
            stringResource(R.string.import_not_deleted, d.name ?: stringResource(R.string.backup_unknown_name)),
            NoticeKind.WARNING,
            tag = UiTags.IMPORT_NOT_DELETED,
        )
    }
    if (step.deletion != null && step.deletion != Deletion.Deleting) {
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_continue)) }
    }
}

@Composable
private fun Ended(vm: ImportPackageViewModel, text: Int) {
    NoticeBox(stringResource(text), NoticeKind.WARNING, tag = UiTags.IMPORT_ERROR)
    OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.import_again))
    }
}
