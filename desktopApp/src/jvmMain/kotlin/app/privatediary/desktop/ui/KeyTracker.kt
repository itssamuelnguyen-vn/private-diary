package app.privatediary.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** Enter and the keypad's Enter: the keys that confirm a dialog (docs/design/desktop-ui.md section 7). */
fun isConfirmKey(key: Key): Boolean = key == Key.Enter || key == Key.NumPadEnter

/**
 * Which confirm keys ([isConfirmKey]) are held down now, as the app window saw them (docs/design/desktop-ui.md
 * section 7). AWT marks no key event as a repeat, so a dialog that opens while Enter is held cannot tell the
 * repeats from a new press by itself: it asks this tracker. The screens ([AppRoot]) and every dialog feed it; it is
 * emptied when the window loses the focus, since the key-up then goes elsewhere. UI thread only.
 */
class KeyTracker {
    private val down = mutableSetOf<Key>()

    /** Records [event] if it is a confirm key; never consumes it. */
    fun onEvent(event: KeyEvent) {
        if (!isConfirmKey(event.key)) return
        when (event.type) {
            KeyEventType.KeyDown -> down += event.key
            KeyEventType.KeyUp -> down -= event.key
        }
    }

    /** Whether Enter or the keypad's Enter is held now. */
    val confirmKeyDown: Boolean get() = down.isNotEmpty()

    fun clear() = down.clear()
}

/** The app's [KeyTracker]; a dialog shown on its own (tests) gets a fresh one. */
val LocalKeyTracker = staticCompositionLocalOf { KeyTracker() }

/**
 * When a dialog's main button may run from the keyboard (docs/design/desktop-ui.md section 7): on the **release** of
 * Enter or the keypad's Enter, and only for a press that began inside this dialog. Key-repeat events of a held key
 * are ignored, and so is a key already held when the dialog appeared ([heldAtStart]): its release only ends the hold.
 */
class EnterGate(heldAtStart: Boolean) {
    /** A confirm key was held before this dialog appeared and has not been released yet. */
    private var blocked = heldAtStart

    /** A fresh press began inside this dialog. */
    private var armed = false

    /** Feeds one confirm-key event; true when it is the release of a press that began here. */
    fun onConfirmKey(type: KeyEventType): Boolean = when (type) {
        KeyEventType.KeyDown -> {
            // Repeats of a held key (blocked or already armed) change nothing.
            if (!blocked) armed = true
            false
        }
        KeyEventType.KeyUp -> {
            val fire = armed && !blocked
            blocked = false
            armed = false
            fire
        }
        else -> false
    }
}
