package app.privatediary.desktop.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertTrue

/** docs/design/desktop-ui.md section 2: every main text/background pair reaches 4.5:1 (WCAG AA), light and dark. */
class AppColorsContrastTest {
    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun pairs(c: AppColors): Map<String, Pair<Color, Color>> = mapOf(
        "text/bg" to (c.text to c.bg),
        "text/side" to (c.text to c.side),
        "text/surface" to (c.text to c.surface),
        "text/row" to (c.text to c.row),
        "text/selected" to (c.text to c.selected),
        "muted/bg" to (c.muted to c.bg),
        "muted/side" to (c.muted to c.side),
        "muted/surface" to (c.muted to c.surface),
        "muted/row" to (c.muted to c.row),
        "muted/selected" to (c.muted to c.selected),
        "onAccent/accent" to (c.onAccent to c.accent),
        "accentInk/accentSoft" to (c.accentInk to c.accentSoft),
        "goldInk/goldSoft" to (c.goldInk to c.goldSoft),
        "chipDraftInk/chipDraft" to (c.chipDraftInk to c.chipDraft),
        "chipReadyInk/chipReady" to (c.chipReadyInk to c.chipReady),
        "noteInk/noteBg" to (c.noteInk to c.noteBg),
        "danger/bg" to (c.danger to c.bg),
        "danger/surface" to (c.danger to c.surface),
        "danger/dangerSoft" to (c.danger to c.dangerSoft),
        "onDanger/danger" to (c.onDanger to c.danger),
        "onDevBanner/devBanner" to (c.onDevBanner to c.devBanner),
    )

    @Test
    fun `light text pairs reach 4,5 to 1`() = check(AppColors.Light)

    @Test
    fun `dark text pairs reach 4,5 to 1`() = check(AppColors.Dark)

    private fun check(colors: AppColors) {
        val failing = pairs(colors).mapValues { (_, p) -> ratio(p.first, p.second) }.filterValues { it < MIN_RATIO }
        assertTrue(failing.isEmpty(), "below 4.5:1: $failing")
    }

    private companion object {
        const val MIN_RATIO = 4.5
    }
}
