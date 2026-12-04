package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.SystemEvent
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * SPEC 5.5, 9.2: the hidden window really registers for session and display notifications, and turns the messages
 * Windows sends into lock events. The messages are sent by the test (`SendMessage`); a real Win+L, sleep and display
 * off are in docs/PENDING-DEVICE.md.
 */
class WindowsSystemEventSourceTest {
    private var window: WindowsMessageWindow? = null
    private var started: AutoCloseable? = null
    private val events = CopyOnWriteArrayList<SystemEvent>()

    @BeforeTest
    fun start() {
        assumeWindows()
        val w = assertNotNull(WindowsMessageWindow.start())
        window = w
        val source = WindowsSystemEventSource(w)
        started = source.start { events += it }
        assertTrue(source.registered)
        // Windows reports the current display state right after the registration; only messages sent below count.
        Thread.sleep(300)
        events.clear()
    }

    @AfterTest
    fun stop() {
        started?.close()
        window?.close()
    }

    private fun send(message: Int, wParam: Long, lParam: Pointer? = null): Long =
        User32.INSTANCE.SendMessage(
            checkNotNull(window?.hwnd), message, WPARAM(wParam), LPARAM(Pointer.nativeValue(lParam)),
        ).toLong()

    private fun displaySetting(guid: String, state: Int): Memory = Memory(24).apply {
        clear()
        // The in-memory (little-endian) layout of the GUID structure, as Windows writes it.
        val structure = Guid.GUID.fromString(guid).apply { write() }
        write(0, structure.pointer.getByteArray(0, 16), 0, 16)
        setInt(16, 4)
        setInt(20, state)
    }

    @Test
    fun `a session lock message becomes SESSION_LOCKED and an unlock is ignored`() {
        send(Win32.WM_WTSSESSION_CHANGE, Win32.WTS_SESSION_LOCK.toLong())
        send(Win32.WM_WTSSESSION_CHANGE, WTS_SESSION_UNLOCK)
        assertEquals(listOf(SystemEvent.SESSION_LOCKED), events.toList())
    }

    @Test
    fun `a suspend broadcast becomes SUSPEND and is answered TRUE`() {
        assertEquals(1L, send(Win32.WM_POWERBROADCAST, Win32.PBT_APMSUSPEND.toLong()))
        send(Win32.WM_POWERBROADCAST, PBT_APMRESUMEAUTOMATIC)
        assertEquals(listOf(SystemEvent.SUSPEND), events.toList())
    }

    @Test
    fun `display off becomes DISPLAY_OFF, display on and other settings do not`() {
        val change = Win32.PBT_POWERSETTINGCHANGE.toLong()
        send(Win32.WM_POWERBROADCAST, change, displaySetting(Win32.GUID_CONSOLE_DISPLAY_STATE, 1))
        send(Win32.WM_POWERBROADCAST, change, displaySetting(OTHER_GUID, 0))
        send(Win32.WM_POWERBROADCAST, change, displaySetting(Win32.GUID_CONSOLE_DISPLAY_STATE, 0))
        assertEquals(listOf(SystemEvent.DISPLAY_OFF), events.toList())
    }

    @Test
    fun `no events after the source is closed`() {
        started?.close()
        started = null
        send(Win32.WM_WTSSESSION_CHANGE, Win32.WTS_SESSION_LOCK.toLong())
        assertEquals(emptyList(), events.toList())
    }

    private companion object {
        const val WTS_SESSION_UNLOCK = 0x8L
        const val PBT_APMRESUMEAUTOMATIC = 0x12L

        // GUID_ACDC_POWER_SOURCE: a power setting that is not the display state.
        const val OTHER_GUID = "{5D3E9A59-E9D5-4B00-A6BD-FF34FF516548}"
    }
}
