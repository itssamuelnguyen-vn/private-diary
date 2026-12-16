package app.privatediary.ui.timeline

import android.database.SQLException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import app.privatediary.data.EntryStore
import app.privatediary.data.InsightsStore
import app.privatediary.data.TagStore
import app.privatediary.data.TaggedEntry
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.components.launchUnlocked
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TimelineItem {
    data class Month(val month: MonthKey) : TimelineItem

    data class Card(val entry: EntrySummary, val tags: List<TagEntity>) : TimelineItem {
        override fun toString() = "Card(${entry.id})"
    }
}

/** Timeline (SPEC 4.3): Paging 3 over the database, newest first, month headers, quick filters. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModel(
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val insights: InsightsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Today in the phone's time zone. */
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {
    private val filterFlow = MutableStateFlow(TimelineFilter())

    var filter: TimelineFilter by mutableStateOf(TimelineFilter())
        private set
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    /** The entries about this day in earlier years (SPEC 4.8). */
    var onThisDay: List<TaggedEntry> by mutableStateOf(emptyList())
        private set

    val items: Flow<PagingData<TimelineItem>> = filterFlow
        .flatMapLatest { f ->
            Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) { source(f) }.flow
                .map { page ->
                    page.map<EntrySummary, TimelineItem> { TimelineItem.Card(it, tagsOf(it.id)) }
                        .insertSeparators { before, after ->
                            monthHeaderBetween(
                                (before as? TimelineItem.Card)?.entry,
                                (after as? TimelineItem.Card)?.entry,
                            )?.let { TimelineItem.Month(it) }
                        }
                }
        }
        .flowOn(io)
        .cachedIn(viewModelScope)

    init {
        refreshTags()
    }

    /** For a card, which is shown without its tags rather than not at all (locked meanwhile, or a failing database). */
    private suspend fun tagsOf(entryId: String): List<TagEntity> = try {
        tagStore.tagsOf(entryId)
    } catch (expected: SessionLockedException) {
        emptyList()
    } catch (expected: SQLException) {
        emptyList()
    }

    /** Locked meanwhile (the screen is about to be removed): an error page instead of a crash. */
    private fun source(f: TimelineFilter): PagingSource<Int, EntrySummary> = try {
        entries.timeline(f)
    } catch (e: SessionLockedException) {
        LockedSource(e)
    }

    fun refreshTags() {
        launchUnlocked(onFailed = { /* The filters keep the tags they had. */ }) {
            tags = withContext(io) { tagStore.all() }
        }
    }

    /** The screen is shown, maybe on another day than before or after an entry was changed. */
    fun refreshOnThisDay() {
        viewModelScope.launch {
            onThisDay = try {
                withContext(io) { insights.onThisDay(today()) }
            } catch (expected: SessionLockedException) {
                emptyList() // locked meanwhile: this screen is being removed
            } catch (expected: SQLException) {
                emptyList() // an extra: the timeline below still shows the diary
            }
        }
    }

    fun toggleFavorites() = applyFilter(filter.copy(favoritesOnly = !filter.favoritesOnly))

    fun toggleTag(tagId: String) = applyFilter(filter.copy(tagId = if (filter.tagId == tagId) null else tagId))

    fun toggleWithPhotos() = applyFilter(filter.copy(withPhotos = !filter.withPhotos))

    private fun applyFilter(value: TimelineFilter) {
        filter = value
        filterFlow.value = value
    }

    private class LockedSource(private val error: Throwable) : PagingSource<Int, EntrySummary>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, EntrySummary> = LoadResult.Error(error)

        override fun getRefreshKey(state: PagingState<Int, EntrySummary>): Int? = null
    }

    private companion object {
        const val PAGE_SIZE = 50
    }
}
