package app.privatediary.ui.search

import app.privatediary.data.SearchQuery
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakeTagStore
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** SPEC 4.7: when a search runs, with what, and what is shown while nothing is searched. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = SearchViewModel(entries, tags, io = dispatcher)

    private fun SearchViewModel.found() = assertIs<SearchState.Found>(state).results.hits.map { it.entry.title }

    @Test
    fun `typing searches once after the last key`() = runTest(dispatcher) {
        entries.create(title = "nhật ký")
        val vm = vm()
        for (text in listOf("n", "nh", "nhậ")) {
            vm.onText(text)
            advanceTimeBy(SearchViewModel.DEBOUNCE_MS - 1)
        }
        assertEquals(0, entries.searches.size, "searched before the user paused")
        advanceUntilIdle()
        assertEquals(listOf("nhậ"), entries.searches.map { it.text })
        assertEquals(listOf("nhật ký"), vm.found())
    }

    @Test
    fun `a filter searches at once and keeps the text`() = runTest(dispatcher) {
        val vm = vm()
        vm.onText("a")
        advanceUntilIdle()
        vm.toggleFavorites()
        runCurrent()
        assertEquals(SearchQuery(text = "a", favoritesOnly = true), entries.searches.last())
    }

    @Test
    fun `the filters work alone and together`() = runTest(dispatcher) {
        val day = LocalDate.of(2026, 12, 5)
        val work = tags.getOrCreate("Việc")
        val both = entries.create(title = "both", entryDate = day, mood = 4, isFavorite = true)
        val plain = entries.create(title = "plain", entryDate = day.minusDays(1), mood = 4)
        tags.attach(both.id, work.id)
        entries.firstPhotos[plain.id] = "p1"
        val vm = vm()
        vm.setMood(4)
        advanceUntilIdle()
        assertEquals(listOf("both", "plain"), vm.found())
        vm.toggleTag(work.id)
        advanceUntilIdle()
        assertEquals(listOf("both"), vm.found())
        vm.toggleTag(work.id)
        vm.toggleWithPhotos()
        advanceUntilIdle()
        assertEquals(listOf("plain"), vm.found())
        vm.toggleWithPhotos()
        vm.setDates(day, null)
        advanceUntilIdle()
        assertEquals(listOf("both"), vm.found())
    }

    @Test
    fun `clearing everything goes back to the start without a search`() = runTest(dispatcher) {
        val vm = vm()
        vm.onText("a")
        vm.setMood(3)
        advanceUntilIdle()
        vm.setMood(null)
        advanceUntilIdle()
        val before = entries.searches.size
        vm.onText("")
        assertEquals(SearchState.Idle, vm.state)
        vm.onText(" -")
        advanceUntilIdle()
        assertEquals(SearchState.Idle, vm.state)
        assertEquals(before, entries.searches.size)
    }

    @Test
    fun `a slow search never replaces the result of a newer one`() = runTest(dispatcher) {
        entries.create(title = "cũ")
        entries.create(title = "mới")
        val vm = vm()
        vm.onText("cũ")
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        vm.onText("mới")
        advanceUntilIdle()
        assertEquals(listOf("mới"), vm.found())
    }

    @Test
    fun `coming back refreshes the results and the tags`() = runTest(dispatcher) {
        val entry = entries.create(title = "a")
        val vm = vm()
        vm.onText("a")
        advanceUntilIdle()
        assertEquals(listOf("a"), vm.found())
        entries.moveToTrash(entry.id)
        tags.getOrCreate("Mới")
        vm.refresh()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.found())
        assertEquals(listOf("Mới"), vm.tags.map { it.name })
    }

    @Test
    fun `a lock during a search is not an error and not a crash`() = runTest(dispatcher) {
        entries.searchError = SessionLockedException()
        val vm = vm()
        vm.onText("a")
        advanceUntilIdle()
        assertEquals(SearchState.Idle, vm.state)
        assertTrue(entries.searches.isNotEmpty())
    }
}
