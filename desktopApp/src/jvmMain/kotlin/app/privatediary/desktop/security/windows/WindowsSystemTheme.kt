package app.privatediary.desktop.security.windows

import app.privatediary.desktop.ui.theme.SystemTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Windows' app mode, followed live (docs/design/desktop-ui.md section 1): Windows broadcasts `WM_SETTINGCHANGE`
 * ("ImmersiveColorSet") to every top-level window when the user switches light/dark, so [window] (the app's hidden
 * message window) re-reads `AppsUseLightTheme` on each one. [read] is replaceable in tests.
 */
class WindowsSystemTheme(
    private val window: WindowsMessageWindow,
    private val read: () -> Boolean = WindowsTheme::appsUseDarkTheme,
) : SystemTheme, AutoCloseable {
    private val mutableDark = MutableStateFlow(read())
    override val dark: StateFlow<Boolean> = mutableDark.asStateFlow()

    private val handler = WindowsMessageWindow.Handler { _, message, _, _ ->
        // Any setting change: re-reading one registry value is cheap, and the broadcast's text is not needed.
        if (message == Win32.WM_SETTINGCHANGE) mutableDark.value = read()
        null
    }

    init {
        window.addHandler(handler)
    }

    override fun close() {
        window.removeHandler(handler)
    }
}
