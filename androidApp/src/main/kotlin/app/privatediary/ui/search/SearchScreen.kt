package app.privatediary.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.SearchHit
import app.privatediary.data.SearchResults
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.EmptyState
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.timeline.EntryCard
import app.privatediary.ui.timeline.MarkedText
import app.privatediary.ui.timeline.PlainExcerpt
import app.privatediary.ui.timeline.TimelineItem

private const val MAX_WIDTH_DP = 640

/**
 * SPEC 4.7, docs/design/android-ui.md section 5.6: the top bar is the search field, below it the filters, then the
 * entries found on the cards of the timeline, with the matches highlighted. Not Material's `SearchBar`: its expanded
 * form opens a window of its own, and its field would not go through [ContentTextField] (no keyboard learning).
 */
@Composable
fun SearchScreen(vm: SearchViewModel, loader: PhotoLoader, onOpen: (String) -> Unit) {
    LaunchedEffect(vm) { vm.refresh() }
    LaunchedEffect(vm) { snapshotFlow { vm.text.text.toString() }.collect(vm::onText) }
    Scaffold(topBar = { SearchField(vm.text) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxSize()) {
                SearchFilters(vm)
                when (val state = vm.state) {
                    SearchState.Idle -> EmptyState(DiaryIcons.Search, stringResource(R.string.search_start))
                    SearchState.Failed -> NoticeBox(
                        stringResource(R.string.search_failed),
                        NoticeKind.WARNING,
                        Modifier.padding(16.dp),
                        UiTags.SEARCH_ERROR,
                    )
                    is SearchState.Found -> Found(state.results, loader, onOpen)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(text: TextFieldState) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Typing starts at once; coming back from an entry keeps the results in view, without the keyboard.
    LaunchedEffect(Unit) { if (text.text.isEmpty()) focus.requestFocus() }
    Surface(color = Diary.colors.bg) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .heightIn(min = 64.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                DiaryIcons.Search,
                contentDescription = null,
                modifier = Modifier.padding(start = 12.dp).size(24.dp),
                tint = Diary.colors.muted,
            )
            ContentTextField(
                text,
                UiTags.SEARCH_FIELD,
                Modifier.weight(1f).focusRequester(focus),
                placeholder = stringResource(R.string.search_hint),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Diary.colors.text),
                imeAction = ImeAction.Search,
                onKeyboardAction = { focusManager.clearFocus() },
                plain = true,
            )
            if (text.text.isNotEmpty()) {
                IconAction(
                    DiaryIcons.Close,
                    stringResource(R.string.search_clear),
                    {
                        text.clearText()
                        focus.requestFocus()
                    },
                    UiTags.SEARCH_CLEAR,
                )
            }
        }
    }
}

@Composable
private fun Found(results: SearchResults, loader: PhotoLoader, onOpen: (String) -> Unit) {
    if (results.hits.isEmpty()) {
        EmptyState(DiaryIcons.Search, stringResource(R.string.search_none))
        return
    }
    val dates = rememberDateLabels()
    val style = SpanStyle(fontWeight = FontWeight.Bold, background = Diary.colors.goldSoft)
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(UiTags.SEARCH_RESULTS),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (results.more) {
            item {
                val count = results.hits.size
                Text(
                    pluralStringResource(R.plurals.search_limit, count, count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Diary.colors.muted,
                    modifier = Modifier.padding(4.dp).testTag(UiTags.SEARCH_MORE),
                )
            }
        }
        items(results.hits, key = { it.entry.id }) { hit ->
            EntryCard(TimelineItem.Card(hit.entry, hit.tags), dates, onOpen, loader, hit.marked(style))
        }
    }
}

/** The card's title and excerpt with the matches in [style]; null when only filters were used. */
private fun SearchHit.marked(style: SpanStyle): MarkedText? {
    val title = markedTitle?.let { snippetText(it, style) } ?: return null
    return MarkedText(title, markedBody?.let { snippetText(PlainExcerpt.of(it), style) } ?: AnnotatedString(""))
}
