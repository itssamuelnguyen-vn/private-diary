package app.privatediary.desktop.security.windows

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Windows' app mode and the title bar (docs/design/desktop-ui.md section 1), against the real Win32 API: the mode is
 * re-read on `WM_SETTINGCHANGE`, and `DwmSetWindowAttribute` accepts both colours for a real window.
 */
class WindowsThemeTest {
    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    @Test
    fun `the app mode is read from the registry without failing`() {
        assumeWindows()
        // Either value is fine: the test only checks the read works on this machine (no exception, stable).
        assertEquals(WindowsTheme.appsUseDarkTheme(), WindowsTheme.appsUseDarkTheme())
    }

    @Test
    fun `the system theme follows a settings change broadcast`() {
        assumeWindows()
        val window = checkNotNull(WindowsMessageWindow.start())
        val dark = AtomicBoolean(false)
        WindowsSystemTheme(window) { dark.get() }.use { theme ->
            assertEquals(false, theme.dark.value)
            dark.set(true)
            User32.INSTANCE.SendMessage(checkNotNull(window.hwnd), Win32.WM_SETTINGCHANGE, WPARAM(0), LPARAM(0))
            assertTrue(eventually { theme.dark.value })
            dark.set(false)
            User32.INSTANCE.SendMessage(checkNotNull(window.hwnd), Win32.WM_SETTINGCHANGE, WPARAM(0), LPARAM(0))
            assertTrue(eventually { !theme.dark.value })
        }
        window.close()
    }

    @Test
    fun `a real window takes a dark and a light title bar`() {
        assumeWindowsDesktop()
        val frame = onEdt { JFrame("pd-title-bar-test").apply { setSize(200, 100) ; addNotify() } }
        try {
            assertTrue(onEdt { WindowsTheme.setDarkTitleBar(frame, dark = true) })
            assertTrue(onEdt { WindowsTheme.setDarkTitleBar(frame, dark = false) })
        } finally {
            onEdt { frame.dispose() }
        }
    }
}
