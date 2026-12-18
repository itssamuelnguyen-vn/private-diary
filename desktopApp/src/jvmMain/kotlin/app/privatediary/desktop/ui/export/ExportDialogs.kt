package app.privatediary.desktop.ui.export

import androidx.compose.foundation.background
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.NewPasswordForm
import app.privatediary.desktop.ui.NoteBox
import app.privatediary.desktop.ui.Paragraph
import app.privatediary.desktop.ui.PrimaryButton
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecondaryButton
import app.privatediary.desktop.ui.SecureDialog
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.main.DateLabels
import app.privatediary.desktop.ui.main.StateChip
import app.privatediary.desktop.ui.theme.AppTheme
import app.privatediary.desktop.ui.wipe
import app.privatediary.shared.transfer.PackageLimits
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Export of the Ready drafts (SPEC 5.4; docs/design/desktop-ui.md section 7): the drafts that will go, a transfer
 * password typed twice with its strength meter (same rule as the main password), a note, then "Chọn nơi lưu…" for the
 * target file (the native dialog, [chooseTarget]; if the app locks meanwhile this dialog is gone and the choice is
 * dropped). Both fields are wiped once the package is written or the dialog leaves the screen ([WipeAfterExport]),
 * not when only the file name must be chosen again (7d-D K12). After success it offers "mark as sent".
 */
@Composable
fun ExportDialog(
    state: ExportUiState,
    deviceName: String,
    chooseTarget: suspend () -> Path?,
    onExport: (Path, CharSequence) -> Unit,
    onPickerFailed: () -> Unit,
    onMarkSent: () -> Unit,
    onClose: () -> Unit,
) {
    val password = rememberTextFieldState()
    val confirm = rememberTextFieldState()
    val words = listOf(deviceName)
    val acceptable = checkNewPassword(password.text, confirm.text, words).acceptable
    val scope = rememberCoroutineScope()
    val picker = remember(scope) { TargetPicker(scope) }
    val canExport = acceptable && !state.busy && state.readyCount > 0 && !picker.picking
    val submit: () -> Unit = {
        if (canExport) {
            // The fields are wiped once the package is written or the dialog closes, not when only the name must be
            // chosen again (7d-D K12: "File đã tồn tại" made the user type both passwords again).
            picker.pick(chooseTarget, onPickerFailed) { target -> onExport(target, password.text) }
        }
    }
    val done = state.exportedName != null
    WipeAfterExport(done, password, confirm)
    SecureDialog(
        tag = UiTags.EXPORT_DIALOG,
        icon = AppIcons.Phone,
        title = S.EXPORT_TITLE.text,
        description = if (done) null else S.EXPORT_BODY.plural(state.readyCount),
        onCancel = onClose,
        cancelEnabled = !state.busy,
        onConfirm = if (done) onMarkSent else submit,
        confirmEnabled = done || canExport,
        focusKey = done,
        footer = {
            SecondaryButton(if (done) S.CLOSE.text else S.CANCEL.text, onClose, UiTags.CLOSE, enabled = !state.busy)
            if (done) {
                PrimaryButton(S.MARK_SENT.text, onMarkSent, UiTags.MARK_SENT_NOW, icon = AppIcons.Check)
            } else {
                PrimaryButton(
                    text = if (state.busy) S.EXPORTING.text else S.EXPORT_CHOOSE_FILE.text,
                    onClick = submit,
                    tag = UiTags.EXPORT_CONFIRM,
                    enabled = canExport,
                    icon = AppIcons.Download,
                )
            }
        },
    ) {
        if (done) {
            Paragraph(S.EXPORT_DONE.format(state.exportedName.orEmpty()), Modifier.testTag(UiTags.EXPORT_DONE))
            NoteBox(S.EXPORT_DONE_HINT.text, UiTags.EXPORT_DONE_HINT)
        } else {
            ReadyList(state.ready)
            NewPasswordForm(password, confirm, words, submit, !state.busy, S.TRANSFER_PASSWORD.text)
            NoteBox(S.EXPORT_USB_HINT.text, UiTags.EXPORT_NOTE)
        }
        state.error?.let { ExportErrorLine(it, state.ready) }
    }
}

/**
 * The transfer password fields are wiped once the package is written and whenever the dialog leaves the screen (closed,
 * or the app locked: review 7e-D I8).
 */
@Composable
private fun WipeAfterExport(done: Boolean, password: TextFieldState, confirm: TextFieldState) {
    LaunchedEffect(done) {
        if (done) {
            password.wipe()
            confirm.wipe()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            password.wipe()
            confirm.wipe()
        }
    }
}

/**
 * Runs the native "save as" dialog for the export dialog, one at a time ([picking]). The dialog is the edge to the
 * platform: whatever it throws goes to `onFailed`, never a crash. If the export dialog leaves the screen meanwhile
 * (the app locked), [scope] is cancelled and the choice is dropped.
 */
private class TargetPicker(private val scope: CoroutineScope) {
    var picking by mutableStateOf(false)
        private set

    fun pick(choose: suspend () -> Path?, onFailed: () -> Unit, onChosen: (Path) -> Unit) {
        picking = true
        scope.launch {
            val target = try {
                choose()
            } catch (expected: CancellationException) {
                throw expected
            } catch (@Suppress("TooGenericExceptionCaught") expected: Throwable) { // boundary: the native dialog
                if (expected is VirtualMachineError) throw expected
                onFailed()
                null
            } finally {
                picking = false
            }
            target?.let(onChosen)
        }
    }
}

/** The drafts that will go: day (Lora 20), title, "248 từ · 2 ảnh", the Ready pill. */
@Composable
private fun ReadyList(drafts: List<DraftSummary>) {
    if (drafts.isEmpty()) return
    FramedList(drafts, Modifier.testTag(UiTags.EXPORT_LIST)) { draft ->
        val c = AppTheme.colors
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                DateLabels.parse(draft.entryDate)?.dayOfMonth?.toString() ?: "—",
                style = AppTheme.type.dialogDay,
                color = c.text,
                modifier = Modifier.width(30.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    draft.title.ifBlank { S.UNTITLED.text },
                    style = AppTheme.type.cardTitle,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = buildList {
                    add(S.WORD_COUNT.plural(draft.wordCount))
                    if (draft.attachmentCount > 0) add(S.IMAGE_COUNT.plural(draft.attachmentCount))
                }
                Text(details.joinToString(" · "), style = AppTheme.type.caption, color = c.muted)
            }
            StateChip(draft)
        }
    }
}

/** A bordered list in a dialog (radius 12, `row` lines between items), scrolling past about four rows. */
@Composable
internal fun <T> FramedList(items: List<T>, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    val c = AppTheme.colors
    val shape = RoundedCornerShape(12.dp)
    LazyColumn(
        modifier.fillMaxWidth().heightIn(max = 236.dp).clip(shape).border(1.dp, c.border, shape),
    ) {
        items(items) { item ->
            Column(Modifier.fillMaxWidth().background(c.row).padding(horizontal = 14.dp, vertical = 10.dp)) {
                row(item)
            }
        }
    }
}

@Composable
private fun ExportErrorLine(error: ExportError, ready: List<DraftSummary>) {
    val text = when (error) {
        ExportError.PASSWORD_TOO_SHORT, ExportError.PASSWORD_TOO_WEAK -> S.PASSWORD_NOT_ACCEPTED.text
        ExportError.NOTHING_READY -> S.NOTHING_READY.text
        ExportError.TARGET_EXISTS -> S.TARGET_EXISTS.text
        ExportError.WRITE_FAILED -> S.WRITE_FAILED.text
        ExportError.PICKER_FAILED -> S.SAVE_PICKER_FAILED.text
        ExportError.TOO_MANY_TAGS_IN_DRAFT -> {
            val title = ready.firstOrNull { it.tags.size > PackageLimits.TAGS_PER_ITEM }?.title.orEmpty()
            S.EXPORT_DRAFT_TAGS.format(title.ifBlank { S.UNTITLED.text }, PackageLimits.TAGS_PER_ITEM)
        }
        ExportError.TOO_MANY_TAGS -> S.EXPORT_TOO_MANY_TAGS.format(PackageLimits.TAGS)
    }
    ErrorLine(text)
}

/**
 * Step 1 of "mark as sent" (SPEC 5.4): which drafts will be destroyed, which are kept (changed since the export) or
 * already gone, and whether to delete the package file too (only offered while it is unchanged where it was saved).
 */
@Composable
fun MarkSentDialog(
    state: MarkSentUiState,
    onDeletePackage: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val canConfirm = !state.busy && state.toDestroyTitles.isNotEmpty()
    // With the package deleted too nothing is left to bring the drafts back: Enter never confirms, focus on "Huỷ".
    val irreversible = state.deletePackage && state.packageName != null
    val cancelFocus = remember { FocusRequester() }
    SecureDialog(
        tag = UiTags.MARK_SENT_DIALOG,
        icon = AppIcons.Check,
        title = S.MARK_SENT_TITLE.text,
        description = S.MARK_SENT_BODY.plural(state.toDestroyTitles.size),
        onCancel = onCancel,
        cancelEnabled = !state.busy,
        onConfirm = onConfirm,
        confirmEnabled = canConfirm,
        irreversible = irreversible,
        cancelFocus = cancelFocus,
        footer = {
            SecondaryButton(
                S.CANCEL.text,
                onCancel,
                UiTags.CANCEL,
                enabled = !state.busy,
                modifier = Modifier.focusRequester(cancelFocus),
            )
            PrimaryButton(
                S.MARK_SENT_CONFIRM.text,
                onConfirm,
                UiTags.MARK_SENT_CONFIRM,
                enabled = canConfirm,
                danger = irreversible,
            )
        },
    ) {
        FramedList(state.toDestroyTitles) { title ->
            Text("• " + title.ifBlank { S.UNTITLED.text }, style = AppTheme.type.body, color = AppTheme.colors.text)
        }
        if (state.changedCount > 0) Paragraph(S.MARK_SENT_CHANGED.plural(state.changedCount))
        if (state.goneCount > 0) Paragraph(S.MARK_SENT_GONE.plural(state.goneCount))
        if (state.packageName != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.deletePackage,
                    onCheckedChange = onDeletePackage,
                    modifier = Modifier.testTag(UiTags.DELETE_PACKAGE),
                )
                Text(
                    S.DELETE_PACKAGE.format(state.packageName),
                    style = AppTheme.type.body,
                    color = AppTheme.colors.text,
                )
            }
        }
        NoteBox(S.MARK_SENT_COPIES.text, UiTags.MARK_SENT_COPIES)
    }
}
