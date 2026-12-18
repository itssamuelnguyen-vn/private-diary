package app.privatediary.desktop.security.windows

import com.sun.jna.platform.win32.User32
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * SPEC 5.5, 9.2 (T7) on the real Windows clipboard: the copy carries the three formats that keep it out of the
 * clipboard history and the cloud clipboard, and is cleared after the delay only if it is still ours. This test
 * replaces the clipboard content of the machine it runs on.
 */
class WindowsClipboardTest {
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var window: WindowsMessageWindow? = null

    @BeforeTest
    fun start() {
        assumeWindows()
        assumeClipboardReachable()
        window = assertNotNull(WindowsMessageWindow.start())
    }

    @AfterTest
    fun stop() {
        scheduler.shutdownNow()
        window?.close()
    }

    private fun clipboard(delayMs: Long = 60_000) = WindowsClipboard(checkNotNull(window), scheduler, delayMs)

    private fun format(name: String) = User32.INSTANCE.RegisterClipboardFormat(name)

    /** Reads the clipboard: (text or null, DWORD of each named format or null). */
    private fun <T> readClipboard(block: () -> T): T {
        assertTrue(eventually { User32Ext.INSTANCE.OpenClipboard(null) })
        try {
            return block()
        } finally {
            User32Ext.INSTANCE.CloseClipboard()
        }
    }

    private fun text(): String? = readClipboard {
        User32Ext.INSTANCE.GetClipboardData(Win32.CF_UNICODETEXT)?.let { handle ->
            val p = checkNotNull(Kernel32Ext.INSTANCE.GlobalLock(handle))
            try {
                p.getWideString(0)
            } finally {
                Kernel32Ext.INSTANCE.GlobalUnlock(handle)
            }
        }
    }

    private fun dword(name: String): Int? = readClipboard {
        User32Ext.INSTANCE.GetClipboardData(format(name))?.let { handle ->
            val p = checkNotNull(Kernel32Ext.INSTANCE.GlobalLock(handle))
            try {
                p.getInt(0)
            } finally {
                Kernel32Ext.INSTANCE.GlobalUnlock(handle)
            }
        }
    }

    private fun has(name: String): Boolean =
        readClipboard { User32Ext.INSTANCE.IsClipboardFormatAvailable(format(name)) }

    @Test
    fun `a copy carries the text and the history and cloud exclusion formats`() {
        // Sample text, not diary content.
        assertTrue(clipboard().copy("Mẫu: hôm nay trời mưa"))
        assertEquals("Mẫu: hôm nay trời mưa", text())
        assertTrue(has(WindowsClipboard.EXCLUDE_FORMAT))
        assertEquals(0, dword(WindowsClipboard.HISTORY_FORMAT))
        assertEquals(0, dword(WindowsClipboard.CLOUD_FORMAT))
    }

    @Test
    fun `the copy is cleared after the delay`() {
        assertTrue(clipboard(delayMs = 300).copy("tạm thời"))
        assertTrue(eventually { text() == null })
        assertFalse(has(WindowsClipboard.EXCLUDE_FORMAT))
    }

    @Test
    fun `something copied since is never cleared`() {
        assertTrue(clipboard(delayMs = 500).copy("của app"))
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection("của người dùng"), null)
        Thread.sleep(1_000)
        assertEquals("của người dùng", Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor))
    }

    @Test
    fun `clearIfOurs empties the clipboard at once while it holds our copy`() {
        val c = clipboard()
        assertTrue(c.copy("khoá app"))
        c.clearIfOurs()
        assertEquals(null, text())
    }
}
