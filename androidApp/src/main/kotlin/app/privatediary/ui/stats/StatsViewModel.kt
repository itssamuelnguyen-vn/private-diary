package app.privatediary.ui.stats

import android.database.SQLException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.data.DiaryStats
import app.privatediary.data.InsightsStore
import app.privatediary.data.MoodPeriod
import app.privatediary.data.MoodPoint
import app.privatediary.security.SessionLockedException
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Statistics (SPEC 4.9), computed on the phone each time the screen is shown. */
class StatsViewModel(
    private val store: InsightsStore,
    /** Today in the phone's time zone. */
    private val today: () -> LocalDate = LocalDate::now,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Null until it is read. */
    var stats: DiaryStats? by mutableStateOf(null)
        private set
    var period by mutableStateOf(MoodPeriod.WEEK)
        private set
    var moods: List<MoodPoint> by mutableStateOf(emptyList())
        private set
    var failed by mutableStateOf(false)
        private set

    private var weekStart = DayOfWeek.MONDAY
    private var running: Job? = null

    fun choose(value: MoodPeriod) {
        period = value
        refresh()
    }

    /** The screen is shown, with weeks from [weekStart]. */
    fun show(weekStart: DayOfWeek) {
        this.weekStart = weekStart
        refresh()
    }

    private fun refresh() {
        running?.cancel()
        running = viewModelScope.launch {
            failed = false
            try {
                val day = today()
                moods = withContext(io) { store.moods(day, period, weekStart) }
                stats = withContext(io) { store.stats(day) }
            } catch (expected: SessionLockedException) {
                // Locked meanwhile: this screen is being removed.
            } catch (expected: SQLException) {
                failed = true
            }
        }
    }
}
