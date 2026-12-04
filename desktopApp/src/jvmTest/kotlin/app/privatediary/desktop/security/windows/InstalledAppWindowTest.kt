package app.privatediary.desktop.security.windows

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.IntByReference
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * SPEC 5.5, 5.6, 9.2: the window of an installed copy of the app, running as its own process (pid in the system
 * property `installed.pid`, set by `gradlew :desktopApp:smokeTestInstalledApp`), is excluded from capture. Windows
 * reports the affinity of a window of any process. Skipped in the normal test run.
 */
class InstalledAppWindowTest {
    private val pid: Int? = System.getProperty("installed.pid")?.toIntOrNull()

    @BeforeTest
    fun onlyWithAnInstalledApp() {
        assumeWindows()
        assumeTrue("Needs -Dinstalled.pid", pid != null)
    }

    @Test
    fun `every visible window of the installed app is excluded from capture`() {
        val windows = mutableListOf<HWND>()
        User32.INSTANCE.EnumWindows({ hwnd, _ ->
            val owner = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, owner)
            if (owner.value == pid && User32.INSTANCE.IsWindowVisible(hwnd)) windows += hwnd
            true
        }, null)
        assertTrue(windows.isNotEmpty(), "no visible window of process $pid")
        for (hwnd in windows) {
            val affinity = IntByReference()
            assertTrue(User32Ext.INSTANCE.GetWindowDisplayAffinity(hwnd, affinity))
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, affinity.value)
        }
    }
}
