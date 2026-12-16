package app.privatediary.ui.templates

import android.database.SQLException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.TemplateStore
import app.privatediary.data.db.TemplateEntity
import app.privatediary.security.SessionLockedException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The list of templates (SPEC 4.15): their order and removing one. Emptied when it goes, on every lock too. */
class TemplatesViewModel(
    private val store: TemplateStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Null until it is read. */
    var list: List<TemplateEntity>? by mutableStateOf(null)
        private set
    var failed by mutableStateOf(false)
        private set

    fun refresh() = change { }

    fun move(id: String, up: Boolean) = change { store.move(id, up) }

    fun delete(id: String) = change { store.delete(id) }

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                list = withContext(io) {
                    block()
                    store.all()
                }
                failed = false
            } catch (expected: SessionLockedException) {
                // Locked meanwhile: this screen is being removed.
            } catch (expected: SQLException) {
                failed = true
            }
        }
    }

    override fun onCleared() {
        list = null
    }
}
