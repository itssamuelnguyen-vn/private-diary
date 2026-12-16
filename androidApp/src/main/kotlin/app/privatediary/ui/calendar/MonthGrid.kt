package app.privatediary.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.DayMark
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.moodName
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.MOOD_RANGE
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

internal const val DAYS_PER_WEEK = 7

/** The cells of [month], whole weeks from [firstDay]; null where another month's days would be. */
internal fun monthCells(month: YearMonth, firstDay: DayOfWeek): List<LocalDate?> {
    val before = (month.atDay(1).dayOfWeek.value - firstDay.value + DAYS_PER_WEEK) % DAYS_PER_WEEK
    val days = (1..month.lengthOfMonth()).map(month::atDay)
    val after = (DAYS_PER_WEEK - (before + days.size) % DAYS_PER_WEEK) % DAYS_PER_WEEK
    return List(before) { null } + days + List(after) { null }
}

/** What the grid shows. The week starts on [firstDay] (SPEC 4.6: Monday until it can be chosen in Settings). */
internal class MonthView(
    val month: YearMonth,
    val marks: Map<LocalDate, DayMark>,
    val today: LocalDate,
    val firstDay: DayOfWeek = DayOfWeek.MONDAY,
)

/**
 * The month as seven columns (docs/design/android-ui.md section 5.7). A day with entries has a dot, gold and stronger
 * the better its average mood inside a gold ring that is always visible, grey without a mood; the colour is never
 * alone: TalkBack hears the count and the mood,
 * and the day's sheet shows them.
 */
@Composable
internal fun MonthGrid(view: MonthView, dates: DateLabels, onDay: (LocalDate) -> Unit) {
    val cells = monthCells(view.month, view.firstDay)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // Every day says its weekday itself.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            val week = cells.drop(DAYS_PER_WEEK).take(DAYS_PER_WEEK).filterNotNull()
            week.forEach { day ->
                Text(
                    dates.weekdayShort(day),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = Diary.colors.muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        cells.chunked(DAYS_PER_WEEK).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Day(day, view.marks[day], day == view.today, dates, onDay, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Day(
    day: LocalDate,
    mark: DayMark?,
    isToday: Boolean,
    dates: DateLabels,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val count = mark?.let { pluralStringResource(R.plurals.count_entries, it.entries, it.entries) }
    val spoken = listOfNotNull(dates.long(day), count, mark?.mood?.let { moodName(it) }).joinToString(", ")
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .heightIn(min = 52.dp)
            .clip(shape)
            .then(if (isToday) Modifier.border(1.5.dp, Diary.colors.accent, shape) else Modifier)
            .clickable(role = Role.Button) { onDay(day) }
            .semantics { contentDescription = spoken }
            .testTag(UiTags.CALENDAR_DAY_PREFIX + day),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            day.dayOfMonth.toString(),
            Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyLarge,
            color = Diary.colors.text,
            maxLines = 1,
            softWrap = false,
        )
        val ring = if (mark?.mood == null) Color.Transparent else Diary.colors.gold
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor(mark)).border(1.5.dp, ring, CircleShape))
    }
}

private const val FAINTEST = 0.4f

@Composable
private fun dotColor(mark: DayMark?): Color {
    val mood = mark?.mood
    return when {
        mark == null -> Color.Transparent
        mood == null -> Diary.colors.muted
        else -> {
            val step = (mood - MOOD_RANGE.first).toFloat() / (MOOD_RANGE.last - MOOD_RANGE.first)
            Diary.colors.gold.copy(alpha = FAINTEST + (1 - FAINTEST) * step)
        }
    }
}
