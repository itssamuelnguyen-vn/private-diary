package app.privatediary.ui.theme

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The theme choice (SPEC 3.5 key `theme`, 4.15). Not a secret: a plain DataStore, readable while the app is locked.
 * It stores only `system`, `light` or `dark`.
 */
class ThemePreferenceStore(private val store: DataStore<Preferences>) {
    /** The current choice; [ThemeMode.SYSTEM] when nothing (or something unknown) is stored. */
    val mode: Flow<ThemeMode> = store.data.map { ThemeMode.fromKey(it[KEY]) }

    /** What the user chose, as stored; null when never chosen. */
    val chosen: Flow<String?> = store.data.map { it[KEY] }

    suspend fun set(mode: ThemeMode) {
        store.edit { it[KEY] = mode.key }
    }

    private companion object {
        val KEY = stringPreferencesKey("theme")
    }
}
