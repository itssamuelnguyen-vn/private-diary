package app.privatediary.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import app.privatediary.domain.Reauthenticated
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

/**
 * The two lock settings needed while the app is locked (SPEC 3.5, 4.2, 4.15), in a plain DataStore of their own. What
 * cannot be read, or is not one of the choices, is the default: 30 s, and never deleting anything.
 */
class LockSettings(private val store: DataStore<Preferences>) {
    private val stored: Flow<Preferences> = store.data.retryWhen { e, _ ->
        // The defaults meanwhile; read again, or a later choice would not be followed until the app restarts.
        (e is IOException).also { again ->
            if (again) {
                emit(emptyPreferences())
                delay(RETRY_MS)
            }
        }
    }

    /** One of [TIMEOUTS_SEC]. */
    val timeoutSec: Flow<Int> = stored.map { prefs ->
        prefs[TIMEOUT]?.takeIf { it in TIMEOUTS_SEC } ?: DEFAULT_TIMEOUT_SEC
    }

    /** "Delete everything after 20 wrong passwords" (SPEC 4.2); off unless the user turned it on. */
    val wipeAfterFailures: Flow<Boolean> = stored.map { it[WIPE] ?: false }

    suspend fun setTimeoutSec(seconds: Int) {
        require(seconds in TIMEOUTS_SEC) { "not a choice of this setting" }
        store.edit { it[TIMEOUT] = seconds }
    }

    /** Both ways need the password, typed again just now ([proof], single use). */
    suspend fun setWipeAfterFailures(on: Boolean, proof: Reauthenticated) {
        check(proof.consume()) { "the password must be typed again" }
        store.edit { it[WIPE] = on }
    }

    companion object {
        /** At once, 30 s, 1 min, 5 min. There is a longest one: the app always locks (owner, 2026-12-16). */
        val TIMEOUTS_SEC = listOf(0, 30, 60, 300)
        const val DEFAULT_TIMEOUT_SEC = 30
        private const val RETRY_MS = 1_000L
        private val TIMEOUT = intPreferencesKey("lock_timeout_sec")
        private val WIPE = booleanPreferencesKey("wipe_after_failures")
    }
}
