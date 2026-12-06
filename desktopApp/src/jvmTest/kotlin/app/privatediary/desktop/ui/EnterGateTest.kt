// KeyEvent(key, type) is the only way to build a raw key event; the test injector cannot send key repeats.
@file:OptIn(InternalComposeUiApi::class)

package app.privatediary.desktop.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * docs/design/desktop-ui.md section 7 (review phase-5c-ui #3): a dialog confirms on the release of Enter (or the
 * keypad's Enter), only for a press begun inside it; repeats of a held key and a key held from before never count.
 */
class EnterGateTest {
    private val down = KeyEventType.KeyDown
    private val up = KeyEventType.KeyUp

    /** Feeds [types] in order; returns how many of them confirmed. */
    private fun EnterGate.feed(types: List<KeyEventType>): Int = types.count { onConfirmKey(it) }

    @Test
    fun `a press begun in the dialog confirms on its release, not on its key-down`() {
        val gate = EnterGate(heldAtStart = false)
        assertFalse(gate.onConfirmKey(down))
        assertTrue(gate.onConfirmKey(up))
    }

    @Test
    fun `key repeats of a held key never confirm, its release confirms once`() {
        val gate = EnterGate(heldAtStart = false)
        assertEquals(0, gate.feed(listOf(down, down, down, down)))
        assertEquals(1, gate.feed(listOf(up)))
        assertEquals(0, gate.feed(listOf(up)), "a second release without a press does nothing")
    }

    @Test
    fun `a key held from before the dialog appeared never confirms, the next press does`() {
        val gate = EnterGate(heldAtStart = true)
        assertEquals(0, gate.feed(listOf(down, down, down, up)), "repeats and release of the old hold")
        assertEquals(1, gate.feed(listOf(down, up)), "a fresh press after it")
    }

    @Test
    fun `a release without any press seen in the dialog does nothing`() {
        assertEquals(0, EnterGate(heldAtStart = false).feed(listOf(up)))
    }

    @Test
    fun `the tracker counts Enter and the keypad's Enter, and nothing else`() {
        val keys = KeyTracker()
        keys.onEvent(event(Key.A, down))
        assertFalse(keys.confirmKeyDown)
        keys.onEvent(event(Key.NumPadEnter, down))
        assertTrue(keys.confirmKeyDown)
        keys.onEvent(event(Key.NumPadEnter, up))
        assertFalse(keys.confirmKeyDown)
        keys.onEvent(event(Key.Enter, down))
        keys.onEvent(event(Key.Enter, down)) // a repeat
        assertTrue(keys.confirmKeyDown)
        keys.onEvent(event(Key.Enter, up))
        assertFalse(keys.confirmKeyDown)
    }

    @Test
    fun `the tracker forgets held keys when cleared (the window lost the focus)`() {
        val keys = KeyTracker()
        keys.onEvent(event(Key.Enter, down))
        keys.clear()
        assertFalse(keys.confirmKeyDown)
    }

    private fun event(key: Key, type: KeyEventType): KeyEvent = KeyEvent(key = key, type = type)
}
