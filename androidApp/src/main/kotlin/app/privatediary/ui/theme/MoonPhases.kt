package app.privatediary.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Mood levels 1–5 (SPEC 4.4). */
val MOOD_RANGE: IntRange = 1..5

/**
 * Mood as five moon phases, exactly the paths of docs/design/desktop-ui.md section 5 (22×22 frame, circle r = 9 at
 * (11, 11)): new moon (outline only), crescent, half, gibbous, full, for levels 1–5.
 */
object MoonPhases {
    private const val FRAME = 22f
    private const val STROKE = 1.6f
    private const val CIRCLE = "M11 2a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z"
    private val LIT = mapOf(
        2 to "M11 2 A9 9 0 0 1 11 20 A5 9 0 0 0 11 2 Z",
        3 to "M11 2 A9 9 0 0 1 11 20 Z",
        4 to "M11 2 A9 9 0 0 1 11 20 A5 9 0 0 1 11 2 Z",
    )
    private val phases: Map<Int, ImageVector> by lazy { MOOD_RANGE.associateWith(::build) }

    /** The phase of [level], clamped to 1–5. */
    fun of(level: Int): ImageVector = phases.getValue(level.coerceIn(MOOD_RANGE))

    private fun build(level: Int): ImageVector =
        ImageVector.Builder("moon_$level", FRAME.dp, FRAME.dp, FRAME, FRAME).apply {
            val black = SolidColor(Color.Black)
            val full = level == MOOD_RANGE.last
            addPath(addPathNodes(CIRCLE), fill = if (full) black else null, stroke = black, strokeLineWidth = STROKE)
            LIT[level]?.let { addPath(addPathNodes(it), fill = black) }
        }.build()
}
