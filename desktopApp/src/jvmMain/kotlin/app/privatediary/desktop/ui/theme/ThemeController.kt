package app.privatediary.desktop.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The theme of the running app: the user's [mode] (read from [store] at start, before any unlock) and whether the
 * system is dark now ([system], for [ThemeMode.SYSTEM]). The window follows both as they change.
 */
class ThemeController(private val store: ThemePreferenceStore, val system: SystemTheme) {
    private val mutableMode = MutableStateFlow(store.read())

    val mode: StateFlow<ThemeMode> = mutableMode.asStateFlow()

    /**
     * Applies [mode] at once and stores it. Throws `IOException` if it could not be stored; the choice still holds
     * until the app closes.
     */
    fun select(mode: ThemeMode) {
        mutableMode.value = mode
        store.write(mode)
    }
}
