package app.privatediary.desktop.ui.main

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** SPEC 5.2: Ctrl+N/S/B/I/Enter/L and F11 (Esc leaves focus mode); nothing else is a shortcut. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ShortcutTest {
    @get:Rule
    val rule = createComposeRule()

    private val seen = mutableListOf<Shortcut?>()

    private fun setUp() {
        val focus = FocusRequester()
        rule.setContent {
            Box(
                Modifier.size(10.dp).testTag("keys").focusRequester(focus).focusable().onPreviewKeyEvent {
                    shortcutOf(it)?.let(seen::add)
                    false
                },
            )
        }
        rule.runOnIdle { focus.requestFocus() }
    }

    @Test
    fun `the SPEC shortcuts are recognised`() {
        setUp()
        rule.onNodeWithTag("keys").performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                listOf(Key.N, Key.S, Key.B, Key.I, Key.Enter, Key.L).forEach { pressKey(it) }
            }
            pressKey(Key.F11)
            pressKey(Key.Escape)
        }
        assertEquals<List<Shortcut?>>(
            listOf(
                Shortcut.NEW_DRAFT, Shortcut.SAVE, Shortcut.BOLD, Shortcut.ITALIC, Shortcut.TOGGLE_READY,
                Shortcut.LOCK, Shortcut.FOCUS_MODE, Shortcut.EXIT_FOCUS_MODE,
            ),
            seen,
        )
    }

    @Test
    fun `plain letters and other modifiers are not shortcuts`() {
        setUp()
        rule.onNodeWithTag("keys").performKeyInput {
            pressKey(Key.N)
            withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.L) } }
            withKeyDown(Key.CtrlLeft) { withKeyDown(Key.AltLeft) { pressKey(Key.B) } }
            withKeyDown(Key.CtrlLeft) { pressKey(Key.F11) }
        }
        assertEquals(emptyList<Shortcut?>(), seen)
    }
}
