package app.privatediary.ui.entry

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.TagEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One entry, read from the database each time the screen is shown (after an edit too). */
class EntryViewModel(
    private val id: String,
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var entry: EntryEntity? by mutableStateOf(null)
        private set
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    fun reload() {
        viewModelScope.launch {
            entry = withContext(io) { entries.get(id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
        }
    }

    fun toggleFavorite() {
        val e = entry ?: return
        viewModelScope.launch {
            withContext(io) { entries.setFavorite(id, !e.isFavorite) }
            reload()
        }
    }

    fun moveToTrash(onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(io) { entries.moveToTrash(id) }
            onDone()
        }
    }
}
