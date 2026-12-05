package app.privatediary.desktop.ui.main

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.platform.testTag
import app.privatediary.desktop.ui.FileDialogs
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureAlertDialog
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

/** The main screen (SPEC 5.2): outbox column + editor, dialogs on top. Images can be dropped on the editor. */
@Composable
fun MainScreen(model: MainViewModel, platform: MainPlatform) {
    val state by model.state.collectAsState()
    val drop = remember(model) { FileDrop { model.attachments.add(it) } }

    Surface(Modifier.fillMaxSize().testTag(UiTags.MAIN_SCREEN)) {
        Row(Modifier.fillMaxSize()) {
            if (!state.focusMode) {
                OutboxList(
                    drafts = state.drafts,
                    selectedId = state.selectedId,
                    readyCount = state.readyCount,
                    canMarkSent = model.export.hasReceipt,
                    actions = OutboxListActions(
                        onNew = model::newDraft,
                        onSelect = model::select,
                        onExport = { model.export.open(state.readyCount) },
                        onMarkSent = model.export::prepareMarkSent,
                        onSettings = model.settings::open,
                        onLock = { model.onShortcut(Shortcut.LOCK) },
                    ),
                )
                VerticalDivider()
            }
            Box(
                Modifier.weight(1f).fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = drop),
            ) {
                EditorColumn(model, platform, state)
            }
        }
    }
    MainDialogs(model, platform)
}

/** The dialogs of the main screen: discard, export, mark as sent, settings. */
@Composable
private fun MainDialogs(model: MainViewModel, platform: MainPlatform) {
    val state by model.state.collectAsState()
    val export by model.export.state.collectAsState()
    val markSent by model.export.markSent.collectAsState()
    val settings by model.settings.state.collectAsState()
    if (state.confirmDiscard) {
        SecureAlertDialog(
            onDismissRequest = model::cancelDiscard,
            modifier = Modifier.testTag(UiTags.DISCARD_DIALOG),
            title = { Text(S.DISCARD_TITLE.text) },
            text = { Text(S.DISCARD_BODY.text) },
            confirmButton = {
                Button(onClick = model::confirmDiscard, modifier = Modifier.testTag(UiTags.DISCARD_CONFIRM)) {
                    Text(S.DISCARD.text)
                }
            },
            dismissButton = { TextButton(onClick = model::cancelDiscard) { Text(S.CANCEL.text) } },
        )
    }
    if (export.open) {
        ExportDialog(
            state = export,
            deviceName = settings.deviceName,
            chooseTarget = platform.choosePackageTarget,
            onExport = model.export::export,
            onMarkSent = model.export::prepareMarkSent,
            onClose = model.export::close,
        )
    }
    markSent?.let {
        MarkSentDialog(it, model.export::setDeletePackage, model.export::confirmMarkSent, model.export::cancelMarkSent)
    }
    if (settings.open) {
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
            ),
        )
    }
}

@Composable
private fun EditorColumn(model: MainViewModel, platform: MainPlatform, state: MainUiState) {
    val editor by model.editor.state.collectAsState()
    val thumbnails by model.attachments.thumbnails.collectAsState()
    val problem by model.attachments.problem.collectAsState()
    val current = editor
    when {
        current != null -> EditorPane(
            state = current,
            thumbnails = thumbnails,
            attachmentProblem = problem,
            focusMode = state.focusMode,
            actions = EditorActions(
                onChange = model.editor::edit,
                onToggleReady = model.editor::toggleReady,
                onDiscard = model::requestDiscard,
                onAddImages = { model.attachments.pickAndAdd(platform.pickImages) },
                onRemoveImage = model.attachments::remove,
            ),
        )
        state.selectedDamaged -> DamagedDraft(model::requestDiscard)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Button(onClick = model::newDraft) { Text(S.NEW_DRAFT.text) }
        }
    }
}

@Composable
private fun DamagedDraft(onDiscard: () -> Unit) {
    Box(Modifier.fillMaxSize().testTag(UiTags.DAMAGED_DRAFT), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(S.DAMAGED_DRAFT.text)
            TextButton(onClick = onDiscard, modifier = Modifier.testTag(UiTags.DISCARD)) { Text(S.DISCARD.text) }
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
