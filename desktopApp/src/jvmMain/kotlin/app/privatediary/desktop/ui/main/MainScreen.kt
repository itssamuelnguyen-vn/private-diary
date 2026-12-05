package app.privatediary.desktop.ui.main

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.FileDialogs
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureAlertDialog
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
 * writing area alone. Images can be dropped on the writing area.
 */
@Composable
fun MainScreen(model: MainViewModel, platform: MainPlatform) {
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
                        onExport = { model.export.open(state.readyCount) },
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
                EditorColumn(model, platform, state)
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
