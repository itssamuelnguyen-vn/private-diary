package app.privatediary.desktop.ui.main

import java.nio.file.Path

/** Callbacks of the editor pane. */
class EditorActions(
    val onChange: (EditorChange) -> Unit,
    val onSetReady: (Boolean) -> Unit,
    val onDiscard: () -> Unit,
    val onAddImages: () -> Unit,
    val onRemoveImage: (String) -> Unit,
)

/** Buttons of the navigation column (docs/design/desktop-ui.md section 5). */
class NavigationActions(
    val onNew: () -> Unit,
    val onFilter: (OutboxFilter) -> Unit,
    val onExport: () -> Unit,
    val onMarkSent: () -> Unit,
    val onSettings: () -> Unit,
    val onLock: () -> Unit,
)

/** Native pieces of the main screen (the file dialogs), replaceable in tests. They suspend while open. */
class MainPlatform(
    val pickImages: suspend () -> List<Path>,
    val choosePackageTarget: suspend () -> Path?,
)
