package app.privatediary.desktop.ui.main

import app.privatediary.desktop.ui.settings.SettingsUiState
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.FileDialogs
import app.privatediary.desktop.ui.NoticeBar
import app.privatediary.desktop.ui.UnexpectedErrorNotice
import app.privatediary.desktop.ui.UnexpectedErrors
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.PrimaryButton
import app.privatediary.desktop.ui.SecureDialog
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.SecondaryButton
import app.privatediary.desktop.ui.theme.AppTheme
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.export.ExportDialog
import app.privatediary.desktop.ui.export.MarkSentDialog
import app.privatediary.desktop.ui.settings.SettingsActions
import app.privatediary.desktop.ui.settings.SettingsDialog
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.io.IOException
import java.nio.file.Path

/**
 * The main screen (SPEC 5.2; docs/design/desktop-ui.md section 5): navigation column, list column, writing area,
 * dialogs on top. Below [RAIL_BELOW] wide the navigation becomes a 64 dp icon rail. Focus mode (F11) shows the
 * writing area alone. Images can be dropped on the writing area. Notices (an image problem, an unexpected error)
 * show at the bottom of the writing area.
 */
@Composable
fun MainScreen(model: MainViewModel, platform: MainPlatform, errors: UnexpectedErrors? = null) {
    val state by model.state.collectAsState()
    val canMarkSent by model.export.hasReceipt.collectAsState()
    val drop = remember(model) { FileDrop { model.attachments.add(it) } }
    // Which list the navigation shows: presentation only, dropped with the screen on lock.
    var filter by remember { mutableStateOf(OutboxFilter.ALL) }

    BoxWithConstraints(Modifier.fillMaxSize().background(AppTheme.colors.bg).testTag(UiTags.MAIN_SCREEN)) {
        val rail = maxWidth < RAIL_BELOW
        Row(Modifier.fillMaxSize()) {
            if (!state.focusMode) {
                NavigationPane(
                    rail = rail,
                    filter = filter,
                    allCount = state.drafts.size,
                    readyCount = state.readyCount,
                    canMarkSent = canMarkSent,
                    actions = NavigationActions(
                        onNew = model::newDraft,
                        onFilter = { filter = it },
                        onExport = { model.export.open(state.drafts.filter { it.isReady() }) },
                        onMarkSent = model.export::prepareMarkSent,
                        onSettings = model.settings::open,
                        onLock = { model.onShortcut(Shortcut.LOCK) },
                    ),
                )
                OutboxList(state.drafts.shownFor(filter), state.selectedId, filter, model::select)
            }
            Box(
                Modifier.weight(1f).fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = drop),
            ) {
                EditorColumn(model, platform, state, errors)
            }
        }
    }
    MainDialogs(model, platform)
}

/** Narrower than this, the navigation column becomes an icon rail (docs/design/desktop-ui.md section 5). */
val RAIL_BELOW: Dp = 1100.dp

/** The dialogs of the main screen: discard, export, mark as sent, settings. */
@Composable
private fun MainDialogs(model: MainViewModel, platform: MainPlatform) {
    val state by model.state.collectAsState()
    val export by model.export.state.collectAsState()
    val markSent by model.export.markSent.collectAsState()
    val settings by model.settings.state.collectAsState()
    if (state.confirmDiscard) {
        // Irreversible (crypto-shredding, SPEC 5.3): Enter never discards, the focus starts on "Huỷ".
        val cancelFocus = remember { FocusRequester() }
        SecureDialog(
            tag = UiTags.DISCARD_DIALOG,
            icon = AppIcons.Alert,
            title = S.DISCARD_TITLE.text,
            description = S.DISCARD_BODY.text,
            onCancel = model::cancelDiscard,
            onConfirm = model::confirmDiscard,
            confirmEnabled = true,
            irreversible = true,
            cancelFocus = cancelFocus,
            footer = {
                SecondaryButton(
                    S.CANCEL.text,
                    model::cancelDiscard,
                    UiTags.CANCEL,
                    modifier = Modifier.focusRequester(cancelFocus),
                )
                PrimaryButton(S.DISCARD.text, model::confirmDiscard, UiTags.DISCARD_CONFIRM, danger = true)
            },
        )
    }
    if (export.open) {
        ExportDialog(
            state = export,
            deviceName = settings.deviceName,
            chooseTarget = platform.choosePackageTarget,
            onExport = model.export::export,
            onPickerFailed = model.export::pickerFailed,
            onMarkSent = model.export::prepareMarkSent,
            onClose = model.export::close,
        )
    }
    markSent?.let {
        MarkSentDialog(it, model.export::setDeletePackage, model.export::confirmMarkSent, model.export::cancelMarkSent)
    }
    if (settings.open) SettingsHost(model, settings)
}


/** The settings dialog with its actions and the language choice. */
@Composable
private fun SettingsHost(model: MainViewModel, settings: SettingsUiState) {
    val language by model.settings.languageSetting.state.collectAsState()
    SettingsDialog(
        settings,
        SettingsActions(
            onDeviceName = model.settings::setDeviceName,
            onSaveDeviceName = model.settings::saveDeviceName,
            onPage = model.settings::showPage,
            onChangePassword = model.settings::changePassword,
            onEnableWindowsAccount = model.settings::enableWindowsAccount,
            onDisableWindowsAccount = model.settings::disableWindowsAccount,
            onTheme = model.settings::selectTheme,
            onClose = model.settings::close,
            onLanguage = model.settings.languageSetting::select,
            remainingLockoutMs = model.settings.remainingLockoutMs,
        ),
        language,
    )
}

@Composable
private fun EditorColumn(model: MainViewModel, platform: MainPlatform, state: MainUiState, errors: UnexpectedErrors?) {
    val editor by model.editor.state.collectAsState()
    val thumbnails by model.attachments.thumbnails.collectAsState()
    val current = editor
    var noticeHeight by remember { mutableIntStateOf(0) }
    val toolbarShown = current != null && !state.focusMode && !current.preview
    val noticeBottom = if (toolbarShown) NOTICE_ABOVE_TOOLBAR else NOTICE_BOTTOM
    // 7d-D K14: the writing area ends above a notice, which then never covers the tags or the text.
    val noticeRoom = if (noticeHeight > 0) with(LocalDensity.current) { noticeHeight.toDp() } + noticeBottom else 0.dp
    Box(Modifier.fillMaxSize()) {
        when {
            current != null -> EditorPane(
                state = current,
                thumbnails = thumbnails,
                focusMode = state.focusMode,
                noticeRoom = noticeRoom,
                actions = EditorActions(
                    onChange = model.editor::edit,
                    onSetReady = { ready ->
                        model.editor.toggleReady(from = if (ready) DraftState.DRAFT else DraftState.READY)
                    },
                    onDiscard = model::requestDiscard,
                    onAddImages = { model.attachments.pickAndAdd(platform.pickImages) },
                    onRemoveImage = model.attachments::remove,
                ),
            )
            state.selectedDamaged -> DamagedDraft(model::requestDiscard)
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(S.NOTHING_OPEN.text, style = AppTheme.type.body, color = AppTheme.colors.muted)
            }
        }
        EditorNotices(
            model,
            errors,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp)
                .padding(bottom = noticeBottom)
                .onSizeChanged { noticeHeight = it.height },
        )
    }
}

/** What became of unsaved text (SPEC 5.2): a draft of its own, or the open draft that could not be left. */
@Composable
private fun UnsavedTextNotices(model: MainViewModel) {
    RecoveredNotice(model.afterUnlock)
    val leaving = model.leaving
    val kept by leaving.kept.collectAsState()
    val editor by model.editor.state.collectAsState()
    val failed = editor?.saveStatus == SaveStatus.FAILED
    // Edited, saved, discarded: no longer about what is on the screen.
    LaunchedEffect(failed) { if (!failed) leaving.dismiss() }
    if (!kept) return
    NoticeBar(
        text = S.DRAFT_KEPT_OPEN.text,
        textTag = UiTags.DRAFT_KEPT_OPEN,
        closeTag = UiTags.DRAFT_KEPT_OPEN_DISMISS,
        onClose = leaving::dismiss,
        autoHide = false,
    )
}

/** Text a lock could not save is a draft of its own now, because its draft had changed (SPEC 5.2). */
@Composable
private fun RecoveredNotice(afterUnlock: MainViewModel.AfterUnlock) {
    val recovered by afterUnlock.recovered.collectAsState()
    val failed by afterUnlock.lateFailed.collectAsState()
    if (!recovered && !failed) return
    NoticeBar(
        text = if (failed) S.LATE_TEXT_FAILED.text else S.RECOVERED_NOTICE.text,
        textTag = UiTags.RECOVERED_NOTICE,
        closeTag = UiTags.RECOVERED_NOTICE_DISMISS,
        onClose = afterUnlock::dismiss,
        autoHide = false,
    )
}

/** The notice strips of the writing area, stacked above the format bar (docs/design/desktop-ui.md section 8). */
@Composable
private fun EditorNotices(model: MainViewModel, errors: UnexpectedErrors?, modifier: Modifier) {
    val problem by model.attachments.problem.collectAsState()
    val restoreFailed by model.afterUnlock.restoreFailed.collectAsState()
    val discardFailed by model.discards.failed.collectAsState()
    val packageFailed by model.discards.packageFailed.collectAsState()
    val imageFailed by model.discards.imageFailed.collectAsState()
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        errors?.let { UnexpectedErrorNotice(it) }
        if (restoreFailed) {
            // Text a lock could not save, still unsaved: stays until closed (SPEC 5.2).
            NoticeBar(
                text = S.UNSAVED_AFTER_LOCK.text,
                textTag = UiTags.RESTORE_FAILED,
                closeTag = UiTags.RESTORE_FAILED_DISMISS,
                onClose = model.afterUnlock::dismiss,
                autoHide = false,
            )
        }
        UnsavedTextNotices(model)
        if (discardFailed) {
            // The draft was not destroyed: it is listed again; stays until closed (SPEC 5.3).
            NoticeBar(
                text = S.DISCARD_FAILED.text,
                textTag = UiTags.DISCARD_FAILED,
                closeTag = UiTags.DISCARD_FAILED_DISMISS,
                onClose = model.discards::dismissFailed,
                autoHide = false,
            )
        }
        if (packageFailed) {
            // "Mark as sent" could not delete the package file (SPEC 5.4): the user deletes it; stays until closed.
            NoticeBar(
                text = S.PACKAGE_DELETE_FAILED.format(model.discards.packagesToDelete.joinToString("\n")),
                textTag = UiTags.PACKAGE_DELETE_FAILED,
                closeTag = UiTags.PACKAGE_DELETE_FAILED_DISMISS,
                onClose = model.discards::dismissPackageFailed,
                autoHide = false,
            )
        }
        if (imageFailed) {
            // A removed image could not be removed (SPEC 5.2): it is shown again; stays until closed.
            NoticeBar(
                text = S.IMAGE_REMOVE_FAILED.text,
                textTag = UiTags.IMAGE_REMOVE_FAILED,
                closeTag = UiTags.IMAGE_REMOVE_FAILED_DISMISS,
                onClose = model.discards::dismissImageFailed,
                autoHide = false,
            )
        }
        problem?.let {
            NoticeBar(
                text = problemText(it),
                textTag = UiTags.IMAGE_PROBLEM,
                closeTag = UiTags.IMAGE_PROBLEM_DISMISS,
                onClose = model.attachments::dismissProblem,
                autoHide = true,
            )
        }
    }
}

@Composable
private fun DamagedDraft(onDiscard: () -> Unit) {
    Box(Modifier.fillMaxSize().testTag(UiTags.DAMAGED_DRAFT), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(S.DAMAGED_DRAFT.text, style = AppTheme.type.body, color = AppTheme.colors.danger)
            SecondaryButton(S.DISCARD.text, onDiscard, UiTags.DISCARD)
        }
    }
}

/** Image files dropped from Explorer (SPEC 5.2). Only the file list is read here; the files are read later. */
@OptIn(ExperimentalComposeUiApi::class) // DragAndDropEvent.nativeEvent: the AWT drop event holding the file list.
private class FileDrop(private val onFiles: (List<Path>) -> Unit) : DragAndDropTarget {
    override fun onDrop(event: DragAndDropEvent): Boolean {
        val drop = event.nativeEvent as? DropTargetDropEvent ?: return false
        val files = try {
            (drop.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>).orEmpty()
        } catch (expected: UnsupportedFlavorException) {
            emptyList<Any>()
        } catch (expected: IOException) {
            emptyList<Any>()
        }
        val images = files.filterIsInstance<File>().map { it.toPath() }.filter(FileDialogs::isImageName)
        if (images.isNotEmpty()) onFiles(images)
        return images.isNotEmpty()
    }
}
