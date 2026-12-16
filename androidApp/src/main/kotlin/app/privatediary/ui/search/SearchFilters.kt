package app.privatediary.ui.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.SearchQuery
import app.privatediary.security.SecureDatePickerDialog
import app.privatediary.security.SecureDropdownMenu
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.MoodMoon
import app.privatediary.ui.components.moodName
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings
import app.privatediary.ui.theme.MOOD_RANGE
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The filters of SPEC 4.7, one scrolling row: dates, favourites, photos, mood, then one chip per tag. */
@Composable
internal fun SearchFilters(vm: SearchViewModel) {
    val query = vm.query
    val moodEnabled = LocalDisplaySettings.current.moodEnabled
    // Turned off in Settings while a mood was searched: a filter nobody sees must not narrow the results.
    LaunchedEffect(moodEnabled) { if (!moodEnabled && query.mood != null) vm.setMood(null) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DateChip(query, vm::setDates)
        IconChip(
            query.favoritesOnly,
            stringResource(R.string.favorite),
            if (query.favoritesOnly) DiaryIcons.StarFilled else DiaryIcons.Star,
            UiTags.SEARCH_FAVORITES,
            vm::toggleFavorites,
        )
        IconChip(
            query.withPhotos,
            stringResource(R.string.timeline_filter_photos),
            DiaryIcons.Image,
            UiTags.SEARCH_PHOTOS,
            vm::toggleWithPhotos,
        )
        if (moodEnabled) MoodChip(query.mood, vm::setMood)
        vm.tags.forEach { tag ->
            FilterChip(
                selected = query.tagId == tag.id,
                onClick = { vm.toggleTag(tag.id) },
                label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.widthIn(max = 200.dp).testTag(UiTags.SEARCH_TAG_PREFIX + tag.name),
            )
        }
    }
}

@Composable
private fun IconChip(selected: Boolean, label: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun MoodChip(mood: Int?, onMood: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = mood != null,
            onClick = { open = true },
            label = { Text(if (mood == null) stringResource(R.string.search_filter_mood) else moodName(mood)) },
            modifier = Modifier.testTag(UiTags.SEARCH_MOOD),
        )
        SecureDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.search_mood_any)) },
                onClick = {
                    open = false
                    onMood(null)
                },
                modifier = Modifier.testTag(UiTags.SEARCH_MOOD_ANY),
            )
            for (level in MOOD_RANGE) {
                DropdownMenuItem(
                    text = { Text(moodName(level)) },
                    onClick = {
                        open = false
                        onMood(level)
                    },
                    leadingIcon = { MoodMoon(level) },
                    modifier = Modifier.testTag(UiTags.SEARCH_MOOD_PREFIX + level),
                )
            }
        }
    }
}

@Composable
private fun DateChip(query: SearchQuery, onDates: (LocalDate?, LocalDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconChip(
        selected = query.from != null || query.to != null,
        label = dateLabel(query.from, query.to, rememberDateLabels()),
        icon = DiaryIcons.Calendar,
        tag = UiTags.SEARCH_DATE,
        onClick = { open = true },
    )
    if (open) DateRange(query.from, query.to, onDates) { open = false }
}

@Composable
private fun dateLabel(from: LocalDate?, to: LocalDate?, dates: DateLabels): String = when {
    from == null -> stringResource(R.string.search_filter_date)
    to == null -> stringResource(R.string.search_date_from, dates.numeric(from))
    from == to -> dates.numeric(from)
    else -> stringResource(R.string.search_date_range, dates.numeric(from), dates.numeric(to))
}

/** First and last day, both included; only a first day means "from that day on" (the chip says so). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRange(
    from: LocalDate?,
    to: LocalDate?,
    onDates: (LocalDate?, LocalDate?) -> Unit,
    onClose: () -> Unit,
) {
    // Not rememberDateRangePickerState: that goes into saved state, and what is searched never does (SPEC 4.7).
    val locale = LocalConfiguration.current.locales[0]
    val state = remember { DateRangePickerState(locale, from?.utcMillis(), to?.utcMillis()) }
    SecureDatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onDates(state.selectedStartDateMillis?.utcDate(), state.selectedEndDateMillis?.utcDate())
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.DATE_PICKER_CONFIRM),
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDates(null, null)
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.SEARCH_DATE_CLEAR),
            ) { Text(stringResource(R.string.search_date_clear), color = Diary.colors.text) }
        },
    ) {
        DateRangePicker(state, Modifier.weight(1f).testTag(UiTags.DATE_PICKER))
    }
}

/** The date picker counts days as UTC midnights, whatever the phone's time zone. */
private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
