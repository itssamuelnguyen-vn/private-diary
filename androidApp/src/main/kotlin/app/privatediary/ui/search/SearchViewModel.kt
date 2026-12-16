package app.privatediary.ui.search

import android.database.SQLException
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.EntryStore
import app.privatediary.data.SearchQuery
import app.privatediary.data.SearchResults
import app.privatediary.data.TagStore
import app.privatediary.data.db.TagEntity
import app.privatediary.security.SessionLockedException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SearchState {
    /** Nothing typed and no filter. */
    data object Idle : SearchState

    data class Found(val results: SearchResults) : SearchState

    data object Failed : SearchState
}

/**
 * Search (SPEC 4.7): runs as the user types, [DEBOUNCE_MS] after the last key, and at once when a filter changes; a
 * new search cancels the one before. The text lives only here ([text]), never in saved state, a route or a history:
 * the lock clears the back stack and this ViewModel with it (SPEC 6.6).
 */
class SearchViewModel(
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val text = TextFieldState()

    var query: SearchQuery by mutableStateOf(SearchQuery())
        private set
    var state: SearchState by mutableStateOf(SearchState.Idle)
        private set
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    private var running: Job? = null

    /** The text field changed (the screen collects [text]). */
    fun onText(value: String) {
        if (value != query.text) run(query.copy(text = value), DEBOUNCE_MS)
    }

    fun setDates(from: LocalDate?, to: LocalDate?) = run(query.copy(from = from, to = to))

    fun setMood(mood: Int?) = run(query.copy(mood = mood))

    fun toggleFavorites() = run(query.copy(favoritesOnly = !query.favoritesOnly))

    fun toggleWithPhotos() = run(query.copy(withPhotos = !query.withPhotos))

    fun toggleTag(tagId: String) = run(query.copy(tagId = if (query.tagId == tagId) null else tagId))

    /** The screen is shown, also again after an entry was opened: it may have been edited or deleted there. */
    fun refresh() {
        viewModelScope.launch {
            try {
                tags = withContext(io) { tagStore.all() }
            } catch (expected: SessionLockedException) {
                // Locked meanwhile: this screen is being removed.
            }
        }
        run(query)
    }

    private fun run(next: SearchQuery, delayMs: Long = 0) {
        query = next
        running?.cancel()
        if (next.isEmpty) {
            state = SearchState.Idle
            return
        }
        running = viewModelScope.launch {
            delay(delayMs)
            state = find(next)
        }
    }

    private suspend fun find(query: SearchQuery): SearchState = try {
        SearchState.Found(withContext(io) { entries.search(query) })
    } catch (expected: SessionLockedException) {
        SearchState.Idle
    } catch (expected: SQLException) {
        SearchState.Failed
    }

    companion object {
        const val DEBOUNCE_MS = 200L
    }
}
