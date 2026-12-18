package app.privatediary.desktop.security.windows

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.ptr.IntByReference
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Review 7e-D L6 (and 7d-D K25): a copy that fails half way never leaves the text on the clipboard without the three
 * markers that keep it out of the clipboard history and the cloud clipboard. user32 is a fake here: the real clipboard
 * cannot be made to fail on demand.
 */
class WindowsClipboardFailureTest {
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var window: WindowsMessageWindow? = null

    @BeforeTest
    fun start() {
        assumeWindows()
        window = WindowsMessageWindow.start()
    }

    @AfterTest
    fun stop() {
        scheduler.shutdownNow()
        window?.close()
    }

    /** A clipboard in memory: the formats set since the last empty, in order. [failOn]: the format whose set fails. */
    private class FakeUser32(private val failOn: Int?) : User32Ext {
        val content = mutableListOf<Int>()
        var emptied = 0

        override fun OpenClipboard(hWndNewOwner: HWND?) = true
        override fun CloseClipboard() = true
        override fun EmptyClipboard(): Boolean {
            emptied++
            content.clear()
            return true
        }
        override fun SetClipboardData(uFormat: Int, hMem: Pointer?): Pointer? {
            if (uFormat == failOn) return null
            content += uFormat
            return hMem
        }
        override fun GetClipboardData(uFormat: Int): Pointer? = null
        override fun IsClipboardFormatAvailable(format: Int) = format in content
        override fun GetClipboardSequenceNumber() = content.size
        override fun SetWindowDisplayAffinity(hWnd: HWND, dwAffinity: Int) = true
        override fun GetWindowDisplayAffinity(hWnd: HWND, pdwAffinity: IntByReference) = true
        override fun RegisterPowerSettingNotification(
            hRecipient: HWND,
            powerSettingGuid: Guid.GUID,
            flags: Int,
        ): HANDLE? = null
        override fun UnregisterPowerSettingNotification(handle: HANDLE) = true
    }

    private fun clipboard(user32: User32Ext) = WindowsClipboard(checkNotNull(window), scheduler, 60_000L, user32)

    @Test
    fun `the markers go on before the text`() {
        val fake = FakeUser32(failOn = null)
        assertTrue(clipboard(fake).copy("mẫu"))
        assertEquals(Win32.CF_UNICODETEXT, fake.content.last())
        assertEquals(4, fake.content.size)
    }

    @Test
    fun `a text that cannot be set leaves the clipboard empty`() {
        val fake = FakeUser32(failOn = Win32.CF_UNICODETEXT)
        assertFalse(clipboard(fake).copy("mẫu"))
        assertTrue(fake.content.isEmpty())
        assertEquals(2, fake.emptied, "emptied before writing and again after the failure")
    }

    @Test
    fun `a marker that cannot be set leaves the clipboard empty and the text never goes on`() {
        val marker = com.sun.jna.platform.win32.User32.INSTANCE.RegisterClipboardFormat(WindowsClipboard.HISTORY_FORMAT)
        val fake = FakeUser32(failOn = marker)
        assertFalse(clipboard(fake).copy("mẫu"))
        assertTrue(fake.content.isEmpty())
        assertFalse(Win32.CF_UNICODETEXT in fake.content)
    }
}
