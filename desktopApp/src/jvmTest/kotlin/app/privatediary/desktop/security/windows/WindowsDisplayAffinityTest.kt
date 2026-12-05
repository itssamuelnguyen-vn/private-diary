package app.privatediary.desktop.security.windows

import androidx.compose.ui.awt.ComposeWindow
import java.awt.FileDialog
import java.awt.Window
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * SPEC 5.5, 9.2 (T7): real windows on Windows, checked with `GetWindowDisplayAffinity` that the capture exclusion
 * flag is set. They appear on screen for a moment while the test runs.
 */
class WindowsDisplayAffinityTest {
    @BeforeTest
    fun onlyOnWindowsDesktop() = assumeWindowsDesktop()

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun Window.close() = onEdt { dispose() }

    @Test
    fun `a window is excluded from capture before it is shown`() {
        val frame = onEdt { JFrame("pd-affinity-test").apply { setSize(200, 100) ; addNotify() } }
        try {
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, onEdt { WindowsDisplayAffinity.protect(frame) })
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, onEdt { WindowsDisplayAffinity.current(frame) })
            onEdt { frame.isVisible = true }
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, onEdt { WindowsDisplayAffinity.current(frame) })
        } finally {
            frame.close()
        }
    }

    @Test
    fun `a development run that allows capture leaves the window capturable`() {
        val frame = onEdt { JFrame("pd-affinity-dev-test").apply { setSize(200, 100) ; addNotify() } }
        try {
            assertEquals(Win32.WDA_NONE, onEdt { WindowsDisplayAffinity.protect(frame, allowCapture = true) })
            assertEquals(Win32.WDA_NONE, onEdt { WindowsDisplayAffinity.current(frame) })
        } finally {
            frame.close()
        }
    }

    @Test
    fun `the global listener protects windows nobody protected by hand`() {
        val seen = mutableListOf<Int>()
        val installed = onEdt { WindowsDisplayAffinity.installForAllWindows { _, affinity -> seen += affinity } }
        val dialog = onEdt { JDialog().apply { setSize(200, 100) } }
        try {
            onEdt { dialog.isVisible = true }
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, onEdt { WindowsDisplayAffinity.current(dialog) })
            assert(seen.isNotEmpty() && seen.all { it == Win32.WDA_EXCLUDEFROMCAPTURE })
        } finally {
            dialog.close()
            installed.close()
        }
    }

    @Test
    fun `a real Compose window is excluded from capture`() {
        val installed = onEdt { WindowsDisplayAffinity.installForAllWindows() }
        val window = onEdt { ComposeWindow().apply { setSize(300, 200) } }
        try {
            onEdt { window.isVisible = true }
            assertEquals(Win32.WDA_EXCLUDEFROMCAPTURE, onEdt { WindowsDisplayAffinity.current(window) })
        } finally {
            window.close()
            installed.close()
        }
    }

    @Test
    fun `a native file dialog opens while the global listener is installed`() {
        // The "Thêm ảnh" crash (2026-12-05): JAWT cannot lock the drawing surface of a FileDialog, JNA threw
        // java.lang.Error from the listener inside FileDialog.addNotify, and the app closed.
        val installed = onEdt { WindowsDisplayAffinity.installForAllWindows() }
        val frame = onEdt { JFrame("pd-affinity-owner").apply { setSize(200, 100) ; addNotify() } }
        val dialog = onEdt { FileDialog(frame, "pd-affinity-file-dialog", FileDialog.LOAD) }
        try {
            onEdt { dialog.addNotify() }
            assertEquals(Win32.WDA_NONE, onEdt { WindowsDisplayAffinity.protect(dialog) })
        } finally {
            dialog.close()
            frame.close()
            installed.close()
        }
    }
}
