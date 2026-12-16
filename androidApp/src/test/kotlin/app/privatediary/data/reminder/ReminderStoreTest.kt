package app.privatediary.data.reminder

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** SPEC 3.5, 4.12: outside the database there is the time of the reminder, and nothing at all when it is off. */
class ReminderStoreTest {
    /** In memory: on Windows a second write can fail while another program still reads the file just written. */
    private val data = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
    private val store = ReminderStore(data)

    @Test
    fun `only the time is stored, and turning it off removes it`() = runBlocking {
        assertNull(store.time())
        store.set(LocalTime.of(6, 5))
        assertEquals(LocalTime.of(6, 5), store.time())
        assertEquals(mapOf("reminder_time" to "06:05"), data.data.first().asMap().mapKeys { it.key.name })
        store.set(null)
        assertEquals(emptyMap(), data.data.first().asMap())
    }

    @Test
    fun `a damaged time means no reminder`() = runBlocking {
        data.edit { it[stringPreferencesKey("reminder_time")] = "25:99" }
        assertNull(store.time())
    }
}
