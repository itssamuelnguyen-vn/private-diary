package app.privatediary.desktop.ui.main

import java.nio.file.Path

/** Callbacks of the editor pane. */
class EditorActions(
    val onChange: (EditorChange) -> Unit,
    val onToggleReady: () -> Unit,
    val onDiscard: () -> Unit,
    val onAddImages: () -> Unit,
    val onRemoveImage: (String) -> Unit,
)

/** Buttons of the outbox column. */
class OutboxListActions(
    val onNew: () -> Unit,
    val onSelect: (String) -> Unit,
    val onExport: () -> Unit,
    val onMarkSent: () -> Unit,
    val onSettings: () -> Unit,
    val onLock: () -> Unit,
)

/** Native pieces of the main screen, replaceable in tests. */
class MainPlatform(
    val pickImages: () -> List<Path>,
    val choosePackageTarget: () -> Path?,
)
