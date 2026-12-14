package app.privatediary.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** docs/design/android-ui.md section 2: every main text/background pair reaches 4.5:1 (WCAG AA), light and dark. */
class DiaryColorsContrastTest {
    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun pairs(c: DiaryColors): Map<String, Pair<Color, Color>> = mapOf(
        "text/bg" to (c.text to c.bg),
        "text/side" to (c.text to c.side),
        "text/surface" to (c.text to c.surface),
        "text/row" to (c.text to c.row),
        "text/selected" to (c.text to c.selected),
        "muted/bg" to (c.muted to c.bg),
        "muted/side" to (c.muted to c.side),
        "muted/surface" to (c.muted to c.surface),
        "onAccent/accent" to (c.onAccent to c.accent),
        "accentInk/accentSoft" to (c.accentInk to c.accentSoft),
        "goldInk/goldSoft" to (c.goldInk to c.goldSoft),
        "noteInk/noteBg" to (c.noteInk to c.noteBg),
        "danger/bg" to (c.danger to c.bg),
        "danger/surface" to (c.danger to c.surface),
        "danger/dangerSoft" to (c.danger to c.dangerSoft),
        "onDanger/danger" to (c.onDanger to c.danger),
    )

    private fun check(colors: DiaryColors) {
        val failing = pairs(colors).mapValues { (_, p) -> ratio(p.first, p.second) }.filterValues { it < MIN_RATIO }
        assertTrue(failing.isEmpty(), "below 4.5:1: $failing")
    }

    @Test
    fun `light text pairs reach 4,5 to 1`() = check(DiaryColors.Light)

    @Test
    fun `dark text pairs reach 4,5 to 1`() = check(DiaryColors.Dark)

    @Test
    fun `the material scheme takes its colours from the tokens`() {
        val c = DiaryColors.Dark
        val scheme = c.toColorScheme()
        assertEquals(c.accent, scheme.primary)
        assertEquals(c.bg, scheme.background)
        assertEquals(c.text, scheme.onSurface)
        assertEquals(c.muted, scheme.onSurfaceVariant)
        assertEquals(c.danger, scheme.error)
    }

    private companion object {
        const val MIN_RATIO = 4.5
    }
}
