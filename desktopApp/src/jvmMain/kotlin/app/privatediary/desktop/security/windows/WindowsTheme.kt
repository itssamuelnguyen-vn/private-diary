package app.privatediary.desktop.security.windows

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import java.awt.Window

/**
 * Windows' light/dark mode for apps and the colour of a window's title bar (docs/design/desktop-ui.md section 1).
 */
object WindowsTheme {
    private const val PERSONALIZE_KEY = """Software\Microsoft\Windows\CurrentVersion\Themes\Personalize"""
    private const val APPS_USE_LIGHT_THEME = "AppsUseLightTheme"
    private const val S_OK = 0
    private const val BOOL_BYTES = 4

    /**
     * Whether Windows asks apps to be dark now (`AppsUseLightTheme` = 0 under HKCU). False when the value is missing
     * (older Windows: light) or not on Windows.
     */
    fun appsUseDarkTheme(): Boolean {
        if (!DesktopPlatform.isWindows) return false
        return try {
            Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, PERSONALIZE_KEY, APPS_USE_LIGHT_THEME) &&
                Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, PERSONALIZE_KEY, APPS_USE_LIGHT_THEME) == 0
        } catch (expected: Win32Exception) {
            false
        }
    }

    /**
     * Makes [window]'s title bar dark or light (`DwmSetWindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE)`). Returns
     * whether Windows accepted it; false for a window without a native handle or not on Windows.
     */
    fun setDarkTitleBar(window: Window, dark: Boolean): Boolean {
        val hwnd = WindowsDisplayAffinity.hwndOf(window) ?: return false
        val value = IntByReference(if (dark) 1 else 0)
        val dwm = Dwmapi.INSTANCE
        return dwm.DwmSetWindowAttribute(hwnd, Win32.DWMWA_USE_IMMERSIVE_DARK_MODE, value, BOOL_BYTES) == S_OK ||
            dwm.DwmSetWindowAttribute(hwnd, Win32.DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1, value, BOOL_BYTES) == S_OK
    }
}
