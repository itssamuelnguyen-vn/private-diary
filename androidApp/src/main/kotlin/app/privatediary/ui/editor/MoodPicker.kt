package app.privatediary.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.moodName
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.MOOD_RANGE
import app.privatediary.ui.theme.MoonPhases

/**
 * Mood as five moon phases (SPEC 4.4, docs/design/android-ui.md section 5.5): 40 dp circles in 48 dp targets, the
 * chosen one gold on goldSoft, the others muted. Tapping the chosen level again clears the mood. Each is named for
 * TalkBack and reports whether it is chosen.
 */
@Composable
fun MoodPicker(mood: Int?, onMood: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (level in MOOD_RANGE) {
            MoonButton(level, selected = mood == level) { onMood(if (mood == level) null else level) }
        }
    }
}

@Composable
private fun MoonButton(level: Int, selected: Boolean, onClick: () -> Unit) {
    val c = Diary.colors
    val name = moodName(level)
    Box(
        Modifier
            .size(48.dp)
            .toggleable(value = selected, role = Role.RadioButton, onValueChange = { onClick() })
            .semantics {
                contentDescription = name
                this.selected = selected
            }
            .testTag(UiTags.EDITOR_MOOD_PREFIX + level),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (selected) c.goldSoft else Color.Transparent)
                .border(1.5.dp, if (selected) c.gold else c.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                MoonPhases.of(level),
                contentDescription = null,
                tint = if (selected) c.gold else c.muted,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
