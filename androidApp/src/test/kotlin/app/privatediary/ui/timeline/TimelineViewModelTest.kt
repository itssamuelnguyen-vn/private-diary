package app.privatediary.ui.timeline

import androidx.paging.testing.asSnapshot
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakeInsightsStore
import app.privatediary.ui.FakeTagStore
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** SPEC 4.3, the paged data: newest first, a header at each month, Favourites and tag filters. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun List<TimelineItem>.render() = map {
        when (it) {
            is TimelineItem.Month -> "# " + it.month.key
            is TimelineItem.Card -> it.entry.title + it.tags.joinToString("") { t -> " [" + t.name + "]" }
        }
    }

    @Test
    fun `a lock while the tags of a card are read shows the card without them`() = runTest(dispatcher) {
        entries.create(title = "a", entryDate = LocalDate.of(2026, 12, 3))
        val vm = TimelineViewModel(entries, tags, FakeInsightsStore(), io = dispatcher)
        advanceUntilIdle()
        tags.beforeQuery = { throw SessionLockedException() }
        assertEquals(listOf("# 2026-12", "a"), vm.items.asSnapshot().render())
    }

    @Test
    fun newestFirstGroupedByMonthWithFilters() = runTest(dispatcher) {
        val a = entries.create(title = "a", entryDate = LocalDate.of(2026, 12, 3))
        entries.create(title = "b", entryDate = LocalDate.of(2026, 12, 1), isFavorite = true)
        val c = entries.create(title = "c", entryDate = LocalDate.of(2026, 11, 20))
        val old = entries.create(title = "old", entryDate = LocalDate.of(2025, 12, 31))
        entries.moveToTrash(old.id)
        val work = tags.getOrCreate("Việc")
        tags.attach(a.id, work.id)
        tags.attach(c.id, work.id)
        // One ViewModel per filter: repeated asSnapshot() on one cachedIn flow trips paging-testing.
        fun vm() = TimelineViewModel(entries, tags, FakeInsightsStore(), io = dispatcher)

        assertEquals(listOf("# 2026-12", "a [Việc]", "b", "# 2026-11", "c [Việc]"), vm().items.asSnapshot().render())
        val favourites = vm().apply { toggleFavorites() }
        assertEquals(listOf("# 2026-12", "b"), favourites.items.asSnapshot().render())
        val byTag = vm().apply { toggleTag(work.id) }
        assertEquals(listOf("# 2026-12", "a [Việc]", "# 2026-11", "c [Việc]"), byTag.items.asSnapshot().render())
        val both = vm().apply {
            toggleTag(work.id)
            toggleFavorites()
        }
        assertEquals(emptyList(), both.items.asSnapshot().render())
        // Phase 3a: "Có ảnh" keeps only the entries that have a photo.
        entries.firstPhotos[c.id] = "ph1"
        val withPhotos = vm().apply { toggleWithPhotos() }
        assertEquals(listOf("# 2026-11", "c [Việc]"), withPhotos.items.asSnapshot().render())
        assertTrue(withPhotos.filter.withPhotos)
    }

    @Test
    fun onThisDayIsReadAgainForTheDayItIsAndDisappearsOnALock() = runTest(dispatcher) {
        val insights = FakeInsightsStore()
        insights.earlier = listOf(FakeInsightsStore.entry("a", "2025-12-16", "a"))
        val vm = TimelineViewModel(entries, tags, insights, io = dispatcher)
        vm.refreshOnThisDay()
        advanceUntilIdle()
        assertEquals(listOf("a"), vm.onThisDay.map { it.entry.id })
        insights.error = SessionLockedException()
        vm.refreshOnThisDay()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.onThisDay)
    }
}
