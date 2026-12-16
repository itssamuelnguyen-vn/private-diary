package app.privatediary.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.MoodPeriod
import app.privatediary.data.MoodPoint
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.moodName
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.MOOD_RANGE
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private const val BARS_DP = 120
private const val COLUMN_DP = 48
private const val DAYS_TO_SUNDAY = 6L

/**
 * The average mood of each period (docs/design/android-ui.md section 5.8): one series, so one colour and no legend. The
 * bars start at zero on the 1–5 scale; a period without a mood has no bar, which is not the same as a low one. The line
 * above names the chosen column and its value; every column is at least 48 dp wide and says the same to TalkBack. Opens
 * at the latest period and scrolls back.
 */
@Composable
internal fun MoodChart(points: List<MoodPoint>, period: MoodPeriod) {
    if (points.isEmpty()) return
    var chosen by remember(points) {
        val lastWithMood = points.indexOfLast { it.average != null }
        mutableIntStateOf(if (lastWithMood >= 0) lastWithMood else points.lastIndex)
    }
    val words = points.map { describe(it, period) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            words[chosen],
            // The chosen column says it already.
            Modifier.testTag(UiTags.STATS_MOOD_VALUE).clearAndSetSemantics { contentDescription = words[chosen] },
            style = MaterialTheme.typography.bodyMedium,
        )
        val scroll = rememberScrollState()
        LaunchedEffect(period) { scroll.scrollTo(scroll.maxValue) }
        val width = COLUMN_DP.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll, reverseScrolling = false)) {
            points.forEachIndexed { i, point ->
                Bar(point, axisLabel(point, period), words[i], i == chosen, Modifier.width(width)) { chosen = i }
            }
        }
    }
}

@Composable
private fun Bar(
    point: MoodPoint,
    label: String,
    words: String,
    chosen: Boolean,
    modifier: Modifier,
    onChoose: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (chosen) Diary.colors.selected else Diary.colors.surface)
            .selectable(chosen, onClick = onChoose)
            .semantics { contentDescription = words }
            .testTag(UiTags.STATS_MOOD_PREFIX + point.start),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(BARS_DP.dp).padding(top = 8.dp), contentAlignment = Alignment.BottomCenter) {
            point.average?.let { average ->
                Box(
                    Modifier
                        .width(20.dp)
                        .fillMaxHeight((average / MOOD_RANGE.last).toFloat())
                        .background(Diary.colors.gold, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                )
            }
        }
        HorizontalDivider(color = Diary.colors.border)
        Text(
            label,
            Modifier.padding(vertical = 4.dp).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelSmall,
            color = Diary.colors.muted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** "Tuần 7/12/2026 – 13/12/2026: 3,8 · Vui", or that the period has no mood. */
@Composable
private fun describe(point: MoodPoint, period: MoodPeriod): String {
    val dates = rememberDateLabels()
    val locale = LocalConfiguration.current.locales[0]
    val name = when (period) {
        MoodPeriod.WEEK -> stringResource(
            R.string.stats_week,
            dates.numeric(point.start),
            dates.numeric(point.start.plusDays(DAYS_TO_SUNDAY)),
        )
        MoodPeriod.MONTH ->
            point.start.format(pattern(R.string.stats_month_long)).replaceFirstChar { it.titlecase(locale) }
    }
    val average = point.average ?: return stringResource(R.string.stats_mood_none, name)
    return stringResource(
        R.string.stats_mood_value,
        name,
        String.format(locale, "%.1f", average),
        moodName(average.roundToInt()),
    )
}

@Composable
private fun axisLabel(point: MoodPoint, period: MoodPeriod): String = point.start.format(
    pattern(if (period == MoodPeriod.WEEK) R.string.date_short_pattern else R.string.stats_month_short),
)

@Composable
private fun pattern(id: Int): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = stringResource(id)
    return remember(locale, pattern) { DateTimeFormatter.ofPattern(pattern, locale) }
}
