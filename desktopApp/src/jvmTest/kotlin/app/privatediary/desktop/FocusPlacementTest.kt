package app.privatediary.desktop

import androidx.compose.ui.window.WindowPlacement
import kotlin.test.Test
import kotlin.test.assertEquals

/** F11 focus mode and the window placement (SPEC 5.2; 7d-D: a maximized window must stay so across locks). */
class FocusPlacementTest {
    @Test
    fun `a main screen without focus mode leaves a maximized window maximized`() {
        assertEquals(WindowPlacement.Maximized to null, focusPlacement(false, WindowPlacement.Maximized, null))
    }

    @Test
    fun `focus mode goes full screen and remembers the placement before`() {
        assertEquals(
            WindowPlacement.Fullscreen to WindowPlacement.Maximized,
            focusPlacement(true, WindowPlacement.Maximized, null),
        )
    }

    @Test
    fun `leaving focus mode restores that placement`() {
        assertEquals(
            WindowPlacement.Maximized to null,
            focusPlacement(false, WindowPlacement.Fullscreen, WindowPlacement.Maximized),
        )
        assertEquals(WindowPlacement.Floating to null, focusPlacement(false, WindowPlacement.Fullscreen, null))
    }
}
