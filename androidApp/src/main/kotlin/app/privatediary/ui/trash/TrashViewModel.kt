package app.privatediary.ui.trash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import app.privatediary.data.EntryStore
import app.privatediary.data.db.EntrySummary
import app.privatediary.ui.components.launchUnlocked
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The trash (SPEC 4.11); [clock] gives the days left. */
class TrashViewModel(
    private val entries: EntryStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var items: List<EntrySummary> by mutableStateOf(emptyList())
        private set

    init {
        reload()
    }

    fun now() = clock()

    private fun reload() {
        launchUnlocked { items = withContext(io) { entries.trash() } }
    }

    fun restore(id: String) {
        launchUnlocked {
            withContext(io) { entries.restore(id) }
            reload()
        }
    }

    fun deleteForever(id: String) {
        launchUnlocked {
            withContext(io) { entries.deleteForever(id) }
            reload()
        }
    }
}
