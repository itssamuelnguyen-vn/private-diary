package app.privatediary.ui.trash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.EntryStore
import app.privatediary.data.db.EntrySummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
        viewModelScope.launch { items = withContext(io) { entries.trash() } }
    }

    fun restore(id: String) {
        viewModelScope.launch {
            withContext(io) { entries.restore(id) }
            reload()
        }
    }

    fun deleteForever(id: String) {
        viewModelScope.launch {
            withContext(io) { entries.deleteForever(id) }
            reload()
        }
    }
}
