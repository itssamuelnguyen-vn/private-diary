package app.privatediary.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import app.privatediary.domain.Reauthenticated
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest

/** A DataStore in memory (a file of one can be held open by another program on Windows). */
internal class MemoryDataStore : DataStore<Preferences> {
    override val data = MutableStateFlow(emptyPreferences())

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
        transform(data.value).also { data.value = it }
}

/** SPEC 3.5, 4.2, 4.15: 30 s and "never delete" unless chosen; no time longer than 5 min, no "never". */
class LockSettingsTest {
    private val store = MemoryDataStore()
    private val settings = LockSettings(store)

    @Test
    fun `the defaults are 30 seconds and deleting nothing`() = runBlocking {
        assertEquals(30, settings.timeoutSec.first())
        assertFalse(settings.wipeAfterFailures.first())
    }

    @Test
    fun `the app always locks, after 5 minutes at the latest`() = runBlocking {
        assertEquals(300, LockSettings.TIMEOUTS_SEC.max())
        assertEquals(0, LockSettings.TIMEOUTS_SEC.min())
        for (wrong in listOf(-1, 1, 301, Int.MAX_VALUE)) {
            assertFailsWith<IllegalArgumentException> { settings.setTimeoutSec(wrong) }
            store.edit { it[intPreferencesKey("lock_timeout_sec")] = wrong }
            assertEquals(30, settings.timeoutSec.first(), "$wrong on disk")
        }
        for (right in LockSettings.TIMEOUTS_SEC) {
            settings.setTimeoutSec(right)
            assertEquals(right, settings.timeoutSec.first())
        }
    }

    @Test
    fun `deleting after 20 failures needs the password, on and off`() = runBlocking {
        settings.setWipeAfterFailures(true, Reauthenticated())
        assertTrue(settings.wipeAfterFailures.first())
        val used = Reauthenticated().apply { consume() }
        assertFailsWith<IllegalStateException> { settings.setWipeAfterFailures(false, used) }
        assertTrue(settings.wipeAfterFailures.first())
        settings.setWipeAfterFailures(false, Reauthenticated())
        assertFalse(settings.wipeAfterFailures.first())
    }

    @Test
    fun `after an error the setting is read again and followed`() = runTest {
        var reads = 0
        val flaky = LockSettings(object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (reads++ == 0) throw IOException("test")
                emitAll(store.data)
            }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = error("unused")
        })
        settings.setTimeoutSec(0)
        assertEquals(listOf(30, 0), flaky.timeoutSec.take(2).toList())
    }

    @Test
    fun `a file that cannot be read never deletes anything`() = runBlocking {
        val broken = LockSettings(object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("test") }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = error("unused")
        })
        assertFalse(broken.wipeAfterFailures.first())
        assertEquals(30, broken.timeoutSec.first())
    }
}
