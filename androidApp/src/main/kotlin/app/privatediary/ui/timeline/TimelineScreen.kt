package app.privatediary.ui.timeline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import app.privatediary.R
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.TagEntity
import app.privatediary.ui.UiTags
import app.privatediary.ui.editor.moodEmoji

private const val PREVIEW_LINES = 2

/** SPEC 4.3. Photos (thumbnail, "with photos" filter) come in phase 3. */
@Composable
fun TimelineScreen(vm: TimelineViewModel, onOpen: (String) -> Unit, onNew: () -> Unit) {
    val items = vm.items.collectAsLazyPagingItems()
    TimelineContent(
        filter = vm.filter,
        tags = vm.tags,
        count = items.itemCount,
        itemAt = { items[it] },
        onFavorites = vm::toggleFavorites,
        onTag = vm::toggleTag,
        onOpen = onOpen,
        onNew = onNew,
    )
}

/** The timeline without Paging: the screen passes its LazyPagingItems, the JVM tests a plain list. */
@Composable
internal fun TimelineContent(
    filter: TimelineFilter,
    tags: List<TagEntity>,
    count: Int,
    itemAt: (Int) -> TimelineItem?,
    onFavorites: () -> Unit,
    onTag: (String) -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            FilterBar(filter, tags, onFavorites, onTag)
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag(UiTags.TIMELINE_LIST),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(count = count) { index ->
                    when (val item = itemAt(index)) {
                        is TimelineItem.Month -> Text(
                            stringResource(R.string.timeline_month, item.month.month, item.month.year),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .testTag(UiTags.MONTH_HEADER_PREFIX + item.month.key),
                        )
                        is TimelineItem.Card -> EntryCard(item, onOpen)
                        null -> Unit
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onNew,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag(UiTags.TIMELINE_FAB),
        ) { Text(stringResource(R.string.timeline_new)) }
    }
}

@Composable
private fun FilterBar(filter: TimelineFilter, tags: List<TagEntity>, onFavorites: () -> Unit, onTag: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = filter.favoritesOnly,
            onClick = onFavorites,
            label = { Text(stringResource(R.string.favorite)) },
            modifier = Modifier.testTag(UiTags.FILTER_FAVORITES),
        )
        tags.forEach { tag ->
            FilterChip(
                selected = filter.tagId == tag.id,
                onClick = { onTag(tag.id) },
                label = { Text(tag.name) },
                modifier = Modifier.testTag(UiTags.FILTER_TAG_PREFIX + tag.name),
            )
        }
    }
}

@Composable
private fun EntryCard(item: TimelineItem.Card, onOpen: (String) -> Unit) {
    val e = item.entry
    val firstLine = e.preview.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(e.id) }.testTag(UiTags.ENTRY_CARD_PREFIX + e.id),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(e.entryDate, style = MaterialTheme.typography.labelMedium)
                Text(moodEmoji(e.mood))
                if (e.isFavorite) Text("★")
                if (e.origin == ORIGIN_DESKTOP) {
                    Text(stringResource(R.string.timeline_from_laptop), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                e.title.ifBlank { firstLine },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(e.preview, maxLines = PREVIEW_LINES, overflow = TextOverflow.Ellipsis)
            if (item.tags.isNotEmpty()) {
                Text(item.tags.joinToString(" · ") { it.name }, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private const val ORIGIN_DESKTOP = "desktop"
