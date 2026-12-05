package app.privatediary.desktop.ui.main

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** The keyboard shortcuts of the main screen (SPEC 5.2). */
enum class Shortcut { NEW_DRAFT, SAVE, BOLD, ITALIC, TOGGLE_READY, LOCK, FOCUS_MODE, EXIT_FOCUS_MODE }

private val CTRL_KEYS: Map<Key, Shortcut> = mapOf(
    Key.N to Shortcut.NEW_DRAFT,
    Key.S to Shortcut.SAVE,
    Key.B to Shortcut.BOLD,
    Key.I to Shortcut.ITALIC,
    Key.Enter to Shortcut.TOGGLE_READY,
    Key.NumPadEnter to Shortcut.TOGGLE_READY,
    Key.L to Shortcut.LOCK,
)

private val PLAIN_KEYS: Map<Key, Shortcut> = mapOf(
    Key.F11 to Shortcut.FOCUS_MODE,
    Key.Escape to Shortcut.EXIT_FOCUS_MODE,
)

/** Ctrl+N/S/B/I/Enter/L, F11, and Esc (leaves focus mode); null for any other key. */
fun shortcutOf(event: KeyEvent): Shortcut? {
    if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.isShiftPressed) return null
    return (if (event.isCtrlPressed) CTRL_KEYS else PLAIN_KEYS)[event.key]
}
