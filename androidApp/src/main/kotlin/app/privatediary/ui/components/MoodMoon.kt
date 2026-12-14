package app.privatediary.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.MOOD_RANGE
import app.privatediary.ui.theme.MoonPhases

private val MOOD_NAMES = listOf(R.string.mood_1, R.string.mood_2, R.string.mood_3, R.string.mood_4, R.string.mood_5)

/** "Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui" for levels 1–5 (in the app's language). */
@Composable
fun moodName(level: Int): String = stringResource(MOOD_NAMES[level.coerceIn(MOOD_RANGE) - MOOD_RANGE.first])

/** A mood shown as its moon phase, gold by default, named for TalkBack. */
@Composable
fun MoodMoon(level: Int, modifier: Modifier = Modifier, size: Dp = 18.dp, tint: Color = Diary.colors.gold) {
    Icon(MoonPhases.of(level), contentDescription = moodName(level), tint = tint, modifier = modifier.size(size))
}
