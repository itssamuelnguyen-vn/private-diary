package app.privatediary.ui.timeline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.TaggedEntry
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.theme.Diary

/** How many entries the card shows before "show more". */
private const val SHOWN = 3

/** "On this day" (SPEC 4.8): the entries about this day in earlier years, newest first, above the timeline. */
@Composable
internal fun OnThisDayCard(entries: List<TaggedEntry>, dates: DateLabels, onOpen: (String) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val colors = Diary.colors
    Surface(
        Modifier.fillMaxWidth().testTag(UiTags.ON_THIS_DAY),
        shape = MaterialTheme.shapes.medium,
        color = colors.goldSoft,
        contentColor = colors.goldInk,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                stringResource(R.string.on_this_day),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
            )
            entries.take(if (all) entries.size else SHOWN).forEach { Line(it, dates, onOpen) }
            val more = entries.size - SHOWN
            if (more > 0 && !all) {
                TextButton({ all = true }, Modifier.padding(horizontal = 4.dp).testTag(UiTags.ON_THIS_DAY_MORE)) {
                    Text(pluralStringResource(R.plurals.on_this_day_more, more, more), color = colors.goldInk)
                }
            }
        }
    }
}

@Composable
private fun Line(item: TaggedEntry, dates: DateLabels, onOpen: (String) -> Unit) {
    val e = item.entry
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onOpen(e.id) }
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(UiTags.ON_THIS_DAY_PREFIX + e.id),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            DateLabels.parse(e.entryDate)?.let(dates::numeric).orEmpty(),
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            e.title.ifBlank { PlainExcerpt.of(e.preview) },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = Diary.colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
