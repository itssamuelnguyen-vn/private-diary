package app.privatediary.data.reminder

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.privatediary.domain.ReminderTimes
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.flow.first

/**
 * The time of the reminder (SPEC 3.5 key `reminder_time`), in a plain DataStore of its own: it is needed while the
 * diary is locked. Known limit: whoever can read the app's files learns this time of day, and nothing else. Turning
 * the reminder off removes it.
 */
class ReminderStore(private val store: DataStore<Preferences>) : ReminderTimes {
    override suspend fun time(): LocalTime? = store.data.first()[KEY]?.let { text ->
        try {
            LocalTime.parse(text, FORMAT)
        } catch (expected: DateTimeParseException) {
            null // a damaged value: no reminder
        }
    }

    override suspend fun set(time: LocalTime?) {
        store.edit { if (time == null) it.remove(KEY) else it[KEY] = time.format(FORMAT) }
    }

    private companion object {
        val KEY = stringPreferencesKey("reminder_time")
        val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)
    }
}
