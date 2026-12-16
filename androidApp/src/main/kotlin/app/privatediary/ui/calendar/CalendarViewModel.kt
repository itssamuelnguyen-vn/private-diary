package app.privatediary.ui.calendar

import android.database.SQLException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.DayMark
import app.privatediary.data.InsightsStore
import app.privatediary.data.TaggedEntry
import app.privatediary.security.SessionLockedException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The calendar (SPEC 4.6): the marks of one month and, once a day is chosen, its entries. */
class CalendarViewModel(
    private val store: InsightsStore,
    /** Today in the phone's time zone. */
    val today: () -> LocalDate = LocalDate::now,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var month: YearMonth by mutableStateOf(YearMonth.from(today()))
        private set
    var marks: Map<LocalDate, DayMark> by mutableStateOf(emptyMap())
        private set

    /** The day whose sheet is open. */
    var day: LocalDate? by mutableStateOf(null)
        private set

    /** The entries of [day]; null while they are read. */
    var dayEntries: List<TaggedEntry>? by mutableStateOf(null)
        private set
    var failed by mutableStateOf(false)
        private set

    private var running: Job? = null

    fun show(value: YearMonth) {
        month = value
        marks = emptyMap()
        refresh()
    }

    fun open(value: LocalDate) {
        day = value
        dayEntries = null
        refresh()
    }

    fun closeDay() {
        day = null
        dayEntries = null
    }

    /** Reads again what is shown: an entry may have been written, moved or deleted meanwhile. */
    fun refresh() {
        running?.cancel()
        running = viewModelScope.launch {
            failed = false
            try {
                marks = withContext(io) { store.month(month) }
                dayEntries = day?.let { d -> withContext(io) { store.entriesOn(d) } }
            } catch (expected: SessionLockedException) {
                // Locked meanwhile: this screen is being removed.
            } catch (expected: SQLException) {
                failed = true
            }
        }
    }
}
