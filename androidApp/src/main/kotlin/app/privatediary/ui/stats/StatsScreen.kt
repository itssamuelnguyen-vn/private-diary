package app.privatediary.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.DiaryStats
import app.privatediary.data.MoodPeriod
import app.privatediary.data.db.TagUse
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.components.EmptyState
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.SectionCard
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings
import java.text.NumberFormat

private const val MAX_WIDTH_DP = 640

/**
 * SPEC 4.9, docs/design/android-ui.md section 5.8: four numbers, the average mood by week or month, the tags used most.
 * Everything is computed on the phone; entries in the trash never count.
 */
@Composable
fun StatsScreen(vm: StatsViewModel) {
    val settings = LocalDisplaySettings.current
    LaunchedEffect(vm, settings.weekStart) { vm.show(settings.weekStart) }
    val stats = vm.stats
    Scaffold(
        modifier = Modifier.testTag(UiTags.STATS_SCREEN),
        topBar = { DiaryTopBar(stringResource(R.string.stats_title), onBack = null) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = MAX_WIDTH_DP.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    vm.failed -> NoticeBox(
                        stringResource(R.string.insights_failed),
                        NoticeKind.WARNING,
                        tag = UiTags.INSIGHTS_ERROR,
                    )
                    stats == null -> Unit
                    stats.entries == 0 -> EmptyState(DiaryIcons.Stats, stringResource(R.string.stats_empty))
                    else -> {
                        Numbers(stats)
                        if (settings.moodEnabled) {
                            SectionCard(stringResource(R.string.stats_mood_title)) {
                                Periods(vm.period, vm::choose)
                                MoodChart(vm.moods, vm.period)
                            }
                        }
                        if (stats.topTags.isNotEmpty()) {
                            SectionCard(stringResource(R.string.stats_tags_title)) { TopTags(stats.topTags) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Numbers(stats: DiaryStats) {
    val numbers = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
    TilePair(
        stringResource(R.string.stats_entries) to numbers.format(stats.entries),
        stringResource(R.string.stats_words) to numbers.format(stats.words),
    )
    TilePair(
        stringResource(R.string.stats_streak_current) to days(stats.streaks.current),
        stringResource(R.string.stats_streak_longest) to days(stats.streaks.longest),
    )
}

@Composable
private fun days(count: Int): String = pluralStringResource(R.plurals.stats_days, count, count)

@Composable
private fun TilePair(first: Pair<String, String>, second: Pair<String, String>) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((label, value) in listOf(first, second)) {
            Surface(
                Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {},
                shape = MaterialTheme.shapes.medium,
                color = Diary.colors.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, Diary.colors.border),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = Diary.colors.muted)
                    Text(value, style = Diary.styles.entryTitle)
                }
            }
        }
    }
}

@Composable
private fun Periods(chosen: MoodPeriod, onChoose: (MoodPeriod) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((period, label) in listOf(
            MoodPeriod.WEEK to R.string.stats_by_week,
            MoodPeriod.MONTH to R.string.stats_by_month,
        )) {
            FilterChip(
                selected = period == chosen,
                onClick = { onChoose(period) },
                label = { Text(stringResource(label)) },
                modifier = Modifier.testTag(UiTags.STATS_PERIOD_PREFIX + period.name),
            )
        }
    }
}

/** One bar per tag, as long as its share of the most used one; the name and the count are always written. */
@Composable
private fun TopTags(tags: List<TagUse>) {
    val most = tags.maxOf { it.uses }
    tags.forEach { tag ->
        Box(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}
                .testTag(UiTags.STATS_TAG_PREFIX + tag.name),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(tag.uses.toFloat() / most)
                    .background(Diary.colors.accentSoft, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
            )
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(tag.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.count_entries, tag.uses, tag.uses))
            }
        }
    }
}
