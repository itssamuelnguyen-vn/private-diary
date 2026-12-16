package app.privatediary.data.reminder

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.nio.file.Files
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** SPEC 3.5, 4.12: outside the database there is the time of the reminder, and nothing at all when it is off. */
class ReminderStoreTest {
    private val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
        Files.createTempDirectory("reminder").toFile().resolve("reminder.preferences_pb")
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
