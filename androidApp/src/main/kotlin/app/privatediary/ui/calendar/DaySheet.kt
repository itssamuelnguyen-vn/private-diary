package app.privatediary.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.TaggedEntry
import app.privatediary.security.SecureBottomSheet
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.timeline.EntryCard
import app.privatediary.ui.timeline.TimelineItem

/** The entries of one day (null while they are read) and "write for this day", in a secure window (SPEC 4.6, 9.1). */
@Composable
internal fun DaySheet(
    title: String,
    entries: List<TaggedEntry>?,
    dates: DateLabels,
    loader: PhotoLoader,
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onWrite: () -> Unit,
) {
    SecureBottomSheet(onClose, Modifier.testTag(UiTags.CALENDAR_SHEET)) {
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (entries?.isEmpty() == true) {
                Text(stringResource(R.string.calendar_day_empty), color = Diary.colors.muted)
            }
            // Takes what is left above the button, which always stays in view.
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries.orEmpty(), key = { it.entry.id }) { item ->
                    EntryCard(TimelineItem.Card(item.entry, item.tags), dates, onOpen, loader)
                }
            }
            Button(onWrite, Modifier.fillMaxWidth().testTag(UiTags.CALENDAR_WRITE)) {
                Text(stringResource(R.string.calendar_write))
            }
        }
    }
}
