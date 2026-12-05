package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.theme.AppTheme

/**
 * Mood as five moon phases (docs/design/desktop-ui.md section 5): new moon (outline only), crescent, half, gibbous,
 * full, for levels 1–5. The chosen level is gold on goldSoft, the others muted. Clicking the chosen level again
 * clears the mood. Each button is named for screen readers ("Rất tệ" … "Rất vui") and reports whether it is chosen.
 */
@Composable
fun MoodPicker(mood: Int?, onMood: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(S.MOOD.text, style = AppTheme.type.label, color = AppTheme.colors.muted)
        for (level in MOOD_RANGE) {
            MoonButton(level, selected = mood == level) { onMood(if (mood == level) null else level) }
        }
    }
}

@Composable
private fun MoonButton(level: Int, selected: Boolean, onClick: () -> Unit) {
    val c = AppTheme.colors
    val tint = if (selected) c.gold else c.muted
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(BUTTON)
            .focusOutline(interaction, CircleShape)
            .clip(CircleShape)
            .background(if (selected) c.goldSoft else Color.Transparent)
            .border(BORDER, if (selected) c.gold else c.border, CircleShape)
            .toggleable(
                value = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onValueChange = { onClick() },
            )
            .semantics {
                contentDescription = moodName(level)
                this.selected = selected
            }
            .testTag(UiTags.mood(level)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(MoonPhases.of(level), contentDescription = null, tint = tint, modifier = Modifier.size(ICON))
    }
}

/** "Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui" for levels 1–5. */
fun moodName(level: Int): String = MOOD_NAMES[level.coerceIn(MOOD_RANGE) - MOOD_RANGE.first].text

private val MOOD_NAMES = listOf(S.MOOD_1, S.MOOD_2, S.MOOD_3, S.MOOD_4, S.MOOD_5)

/** The five phases on a 22×22 frame, circle r = 9 at (11, 11), exactly as drawn in the design. */
internal object MoonPhases {
    private const val FRAME = 22f
    private const val STROKE = 1.6f
    private const val CIRCLE = "M11 2a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z"
    private val LIT = mapOf(
        2 to "M11 2 A9 9 0 0 1 11 20 A5 9 0 0 0 11 2 Z",
        3 to "M11 2 A9 9 0 0 1 11 20 Z",
        4 to "M11 2 A9 9 0 0 1 11 20 A5 9 0 0 1 11 2 Z",
    )
    private val phases: Map<Int, ImageVector> by lazy { MOOD_RANGE.associateWith(::build) }

    fun of(level: Int): ImageVector = phases.getValue(level.coerceIn(MOOD_RANGE))

    private fun build(level: Int): ImageVector =
        ImageVector.Builder("moon_$level", FRAME.dp, FRAME.dp, FRAME, FRAME).apply {
            val black = SolidColor(Color.Black)
            val full = level == MOOD_RANGE.last
            addPath(addPathNodes(CIRCLE), fill = if (full) black else null, stroke = black, strokeLineWidth = STROKE)
            LIT[level]?.let { addPath(addPathNodes(it), fill = black) }
        }.build()
}

private val BUTTON = 34.dp
private val ICON = 22.dp
private val BORDER = 1.5.dp
