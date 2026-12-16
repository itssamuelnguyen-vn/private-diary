package app.privatediary.ui.entry

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.TagEntity
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoInfo
import app.privatediary.ui.components.launchUnlocked
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One entry, read from the database each time the screen is shown (after an edit too), with its photo ids. */
class EntryViewModel(
    private val id: String,
    private val entries: EntryStore,
    private val tagStore: TagStore,
    private val photoActions: PhotoActions,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var entry: EntryEntity? by mutableStateOf(null)
        private set
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set
    var photos: List<PhotoInfo> by mutableStateOf(emptyList())
        private set

    fun reload() {
        launchUnlocked {
            entry = withContext(io) { entries.get(id) }
            tags = withContext(io) { tagStore.tagsOf(id) }
            photos = withContext(io) { photoActions.photos(id) }
        }
    }

    fun toggleFavorite() {
        val e = entry ?: return
        launchUnlocked {
            withContext(io) { entries.setFavorite(id, !e.isFavorite) }
            reload()
        }
    }

    fun moveToTrash(onDone: () -> Unit) {
        launchUnlocked {
            withContext(io) { entries.moveToTrash(id) }
            onDone()
        }
    }

    /** The screen is gone, with every lock too: its entry does not wait for Compose to draw again (SPEC 6.6). */
    override fun onCleared() {
        entry = null
        tags = emptyList()
        photos = emptyList()
    }
}
