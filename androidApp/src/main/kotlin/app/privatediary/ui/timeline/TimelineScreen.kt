package app.privatediary.ui.timeline

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import app.privatediary.R
import app.privatediary.data.TaggedEntry
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.TagEntity
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.components.EmptyState
import app.privatediary.ui.components.MenuEntry
import app.privatediary.ui.components.MoodMoon
import app.privatediary.ui.components.OverflowMenu
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.photos.EncryptedPhoto
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.photos.PhotoSizes
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings
import java.time.LocalDate

private const val PREVIEW_LINES = 2
private const val MAX_CARD_TAGS = 2
private const val MAX_WIDTH_DP = 640

/** Where the timeline's top bar leads (docs/design/android-ui.md section 5.3). */
class TimelineNav(
    val onOpen: (String) -> Unit,
    val onNew: () -> Unit,
    val onTags: () -> Unit,
    val onTrash: () -> Unit,
)

/** The thumbnails of the cards and what to tell the user once after an unlock (phase 3a). */
class TimelinePhotos(
    val loader: PhotoLoader,
    val onWithPhotos: () -> Unit,
    val notices: @Composable () -> Unit = {},
)

/**
 * SPEC 4.3, docs/design/android-ui.md section 5.3. The tabs lead to the other main screens, the ⋮ menu of the top bar
 * to the tags and the trash. "On this day" comes first while no filter is on. Cards show the first photo's thumbnail;
 * the "Có ảnh" chip keeps only entries with photos (phase 3a). [notices] are one-time notices shown above the list
 * after
 * an unlock (a picker or photos stopped by the lock).
 */
@Composable
fun TimelineScreen(vm: TimelineViewModel, nav: TimelineNav, loader: PhotoLoader, notices: @Composable () -> Unit) {
    val items = vm.items.collectAsLazyPagingItems()
    LaunchedEffect(vm) { vm.refreshOnThisDay() }
    TimelineContent(
        filter = vm.filter,
        tags = vm.tags,
        count = items.itemCount,
        loaded = items.loadState.refresh is LoadState.NotLoading,
        itemAt = { items[it] },
        onFavorites = vm::toggleFavorites,
        onTag = vm::toggleTag,
        nav = nav,
        photos = TimelinePhotos(loader, vm::toggleWithPhotos, notices),
        onThisDay = if (LocalDisplaySettings.current.onThisDayEnabled) vm.onThisDay else emptyList(),
    )
}

/** The timeline without Paging: the screen passes its LazyPagingItems, the JVM tests a plain list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimelineContent(
    filter: TimelineFilter,
    tags: List<TagEntity>,
    count: Int,
    loaded: Boolean,
    itemAt: (Int) -> TimelineItem?,
    onFavorites: () -> Unit,
    onTag: (String) -> Unit,
    nav: TimelineNav,
    photos: TimelinePhotos,
    onThisDay: List<TaggedEntry> = emptyList(),
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            DiaryTopBar(stringResource(R.string.timeline_title), onBack = null, scrollBehavior = scroll) {
                TimelineActions(nav)
            }
        },
        floatingActionButton = {
            val label = stringResource(R.string.timeline_new)
            ExtendedFloatingActionButton(
                onClick = nav.onNew,
                icon = { Icon(DiaryIcons.Edit, contentDescription = null) },
                text = { Text(label) },
                containerColor = Diary.colors.accent,
                contentColor = Diary.colors.onAccent,
                // Material hides the label from accessibility (it animates it in a cleared node), so the button names
                // itself; screen readers had nothing to read (7d-A, 2026-12-18).
                modifier = Modifier.testTag(UiTags.TIMELINE_FAB).semantics { contentDescription = label },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxSize()) {
                Column(Modifier.padding(horizontal = 16.dp)) { photos.notices() }
                val filtered = filter != TimelineFilter()
                if (tags.isNotEmpty() || filtered || count > 0) {
                    FilterBar(filter, tags, Filters(onFavorites, photos.onWithPhotos, onTag))
                }
                when {
                    count > 0 -> {
                        val earlier = if (filtered) emptyList() else onThisDay
                        Entries(count, itemAt, nav.onOpen, photos.loader, earlier)
                    }
                    !loaded -> Unit
                    filtered -> EmptyState(DiaryIcons.Book, stringResource(R.string.timeline_empty_filtered))
                    else -> EmptyState(DiaryIcons.Book, stringResource(R.string.timeline_empty)) {
                        FilledTonalButton(
                            onClick = nav.onNew,
                            modifier = Modifier.testTag(UiTags.TIMELINE_EMPTY_NEW),
                        ) {
                            Text(stringResource(R.string.timeline_new))
                        }
                    }
                }
            }
        }
    }
}

/** The ⋮ menu: tags and trash. */
@Composable
private fun TimelineActions(nav: TimelineNav) {
    OverflowMenu(
        listOf(
            MenuEntry(stringResource(R.string.tags_title), UiTags.TIMELINE_MENU_TAGS, onClick = nav.onTags),
            MenuEntry(
                stringResource(R.string.trash_title),
                UiTags.TIMELINE_MENU_TRASH,
                onClick = nav.onTrash,
            ),
        ),
    )
}

@Composable
private fun Entries(
    count: Int,
    itemAt: (Int) -> TimelineItem?,
    onOpen: (String) -> Unit,
    loader: PhotoLoader,
    onThisDay: List<TaggedEntry>,
) {
    val dates = rememberDateLabels()
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(UiTags.TIMELINE_LIST),
        // 88 dp below the last card: the FAB never covers it (audit #8).
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onThisDay.isNotEmpty()) item { OnThisDayCard(onThisDay, dates, onOpen) }
        items(count = count) { index ->
            when (val item = itemAt(index)) {
                is TimelineItem.Month -> Text(
                    dates.month(LocalDate.of(item.month.year, item.month.month, 1)),
                    style = Diary.styles.groupLabel,
                    color = Diary.colors.muted,
                    modifier = Modifier
                        .padding(top = 16.dp, bottom = 4.dp, start = 4.dp)
                        .testTag(UiTags.MONTH_HEADER_PREFIX + item.month.key),
                )
                is TimelineItem.Card -> EntryCard(item, dates, onOpen, loader)
                null -> Unit
            }
        }
    }
}

private class Filters(val onFavorites: () -> Unit, val onWithPhotos: () -> Unit, val onTag: (String) -> Unit)

@Composable
private fun FilterBar(filter: TimelineFilter, tags: List<TagEntity>, on: Filters) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = filter.favoritesOnly,
            onClick = on.onFavorites,
            label = { Text(stringResource(R.string.favorite)) },
            leadingIcon = {
                Icon(
                    if (filter.favoritesOnly) DiaryIcons.StarFilled else DiaryIcons.Star,
                    contentDescription = null,
                    tint = Diary.colors.gold,
                    modifier = Modifier.size(18.dp),
                )
            },
            modifier = Modifier.testTag(UiTags.FILTER_FAVORITES),
        )
        FilterChip(
            selected = filter.withPhotos,
            onClick = on.onWithPhotos,
            label = { Text(stringResource(R.string.timeline_filter_photos)) },
            leadingIcon = { Icon(DiaryIcons.Image, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.testTag(UiTags.FILTER_PHOTOS),
        )
        tags.forEach { tag ->
            FilterChip(
                selected = filter.tagId == tag.id,
                onClick = { on.onTag(tag.id) },
                label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.widthIn(max = 200.dp).testTag(UiTags.FILTER_TAG_PREFIX + tag.name),
            )
        }
    }
}

/** The title and the excerpt of a card found by a search, with the matches highlighted (SPEC 4.7). */
internal class MarkedText(val title: AnnotatedString, val excerpt: AnnotatedString)

/** The card of an entry, on the timeline and in the search results ([marked] then replaces its title and excerpt). */
@Composable
internal fun EntryCard(
    item: TimelineItem.Card,
    dates: DateLabels,
    onOpen: (String) -> Unit,
    loader: PhotoLoader,
    marked: MarkedText? = null,
) {
    val e = item.entry
    val title = marked?.title ?: AnnotatedString(e.title)
    val excerpt = marked?.excerpt ?: AnnotatedString(PlainExcerpt.of(e.preview))
    val date = DateLabels.parse(e.entryDate)
    val c = Diary.colors
    Card(
        onClick = { onOpen(e.id) },
        modifier = Modifier.fillMaxWidth().testTag(UiTags.ENTRY_CARD_PREFIX + e.id),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = c.surface, contentColor = c.text),
        border = BorderStroke(1.dp, c.border),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.width(44.dp).semantics { if (date != null) contentDescription = dates.long(date) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(date?.dayOfMonth?.toString().orEmpty(), style = Diary.styles.dayNumber)
                if (date != null) {
                    Text(dates.weekdayShort(date), style = MaterialTheme.typography.labelSmall, color = c.muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val mood = e.mood.takeIf { LocalDisplaySettings.current.moodEnabled }
                CardTitle(if (title.isBlank()) excerpt else title, mood, e.isFavorite)
                if (title.isNotBlank() && excerpt.isNotEmpty()) {
                    Text(
                        excerpt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.muted,
                        maxLines = PREVIEW_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CardFooter(item.tags, e.origin == ORIGIN_DESKTOP)
            }
            e.firstPhotoId?.let { photoId ->
                EncryptedPhoto(
                    photoId,
                    PhotoSizes.THUMBNAIL,
                    loader,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                        .testTag(UiTags.TIMELINE_THUMB_PREFIX + e.id),
                )
            }
        }
    }
}

@Composable
private fun CardTitle(title: AnnotatedString, mood: Int?, favorite: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        mood?.let { MoodMoon(it) }
        if (favorite) {
            Icon(
                DiaryIcons.StarFilled,
                contentDescription = stringResource(R.string.favorite),
                tint = Diary.colors.gold,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun CardFooter(tags: List<TagEntity>, fromLaptop: Boolean) {
    if (tags.isEmpty() && !fromLaptop) return
    val c = Diary.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.take(MAX_CARD_TAGS).forEach { tag ->
            Surface(color = c.accentSoft, contentColor = c.accentInk, shape = MaterialTheme.shapes.extraLarge) {
                Text(
                    tag.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (tags.size > MAX_CARD_TAGS) {
            Text(
                stringResource(R.string.timeline_more_tags, tags.size - MAX_CARD_TAGS),
                style = MaterialTheme.typography.labelSmall,
                color = c.muted,
            )
        }
        if (fromLaptop) {
            Icon(DiaryIcons.Laptop, contentDescription = null, tint = c.muted, modifier = Modifier.size(14.dp))
            Text(
                stringResource(R.string.timeline_from_laptop),
                style = MaterialTheme.typography.labelSmall,
                color = c.muted,
            )
        }
    }
}

private const val ORIGIN_DESKTOP = "desktop"
