package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.SystemEvent
import app.privatediary.desktop.security.SystemEventSource
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Wtsapi32
import com.sun.jna.platform.win32.WinNT.HANDLE

/**
 * Windows events that lock the app at once (SPEC 5.5, 9.2), received by [window]:
 * - `WM_WTSSESSION_CHANGE` / `WTS_SESSION_LOCK` (Win+L, lid closed with sign-in on wake): [SystemEvent.SESSION_LOCKED],
 *   after `WTSRegisterSessionNotification`;
 * - `WM_POWERBROADCAST` / `PBT_APMSUSPEND` (sleep, hibernate): [SystemEvent.SUSPEND];
 * - `WM_POWERBROADCAST` / `PBT_POWERSETTINGCHANGE` for `GUID_CONSOLE_DISPLAY_STATE` = 0 (display off; covers Modern
 *   Standby): [SystemEvent.DISPLAY_OFF], after `RegisterPowerSettingNotification`.
 * Events arrive on the window's message thread.
 */
class WindowsSystemEventSource(private val window: WindowsMessageWindow) : SystemEventSource {
    /** Whether both registrations succeeded at the last [start] (shown as a warning if not). */
    @Volatile
    var registered: Boolean = false
        private set

    override fun start(listener: (SystemEvent) -> Unit): AutoCloseable {
        val hwnd = checkNotNull(window.hwnd) { "No message window" }
        val handler = WindowsMessageWindow.Handler { _, message, wParam, lParam ->
            // LPARAM.toPointer() gives an opaque pointer that cannot be read: build a readable one.
            val setting = lParam.toLong().takeIf { it != 0L }?.let(::Pointer)
            val event = toEvent(message, wParam.toLong(), setting)
            if (event != null) listener(event)
            if (message == Win32.WM_POWERBROADCAST) TRUE else null
        }
        window.addHandler(handler)
        val session = Wtsapi32.INSTANCE.WTSRegisterSessionNotification(hwnd, Win32.NOTIFY_FOR_THIS_SESSION)
        val display: HANDLE? = User32Ext.INSTANCE.RegisterPowerSettingNotification(
            hwnd,
            Guid.GUID.fromString(Win32.GUID_CONSOLE_DISPLAY_STATE),
            Win32.DEVICE_NOTIFY_WINDOW_HANDLE,
        )
        registered = session && display != null
        return AutoCloseable {
            if (session) Wtsapi32.INSTANCE.WTSUnRegisterSessionNotification(hwnd)
            display?.let { User32Ext.INSTANCE.UnregisterPowerSettingNotification(it) }
            window.removeHandler(handler)
        }
    }

    private companion object {
        const val TRUE = 1L

        // POWERBROADCAST_SETTING: GUID PowerSetting (16 B), DWORD DataLength, UCHAR Data[DataLength].
        const val SETTING_LENGTH_OFFSET = 16L
        const val SETTING_DATA_OFFSET = 20L
        const val DWORD_BYTES = 4
        const val GUID_BYTES = 16

        fun toEvent(message: Int, wParam: Long, lParam: Pointer?): SystemEvent? = when {
            message == Win32.WM_WTSSESSION_CHANGE && wParam == Win32.WTS_SESSION_LOCK.toLong() ->
                SystemEvent.SESSION_LOCKED
            message != Win32.WM_POWERBROADCAST -> null
            wParam == Win32.PBT_APMSUSPEND.toLong() -> SystemEvent.SUSPEND
            wParam == Win32.PBT_POWERSETTINGCHANGE.toLong() && lParam != null && isDisplayOff(lParam) ->
                SystemEvent.DISPLAY_OFF
            else -> null
        }

        /** GUID_CONSOLE_DISPLAY_STATE in the in-memory layout Windows writes into POWERBROADCAST_SETTING. */
        private val DISPLAY_STATE_GUID: ByteArray =
            Guid.GUID.fromString(Win32.GUID_CONSOLE_DISPLAY_STATE).run {
                write()
                pointer.getByteArray(0, GUID_BYTES)
            }

        private fun isDisplayOff(setting: Pointer): Boolean =
            setting.getByteArray(0, GUID_BYTES).contentEquals(DISPLAY_STATE_GUID) &&
                setting.getInt(SETTING_LENGTH_OFFSET) >= DWORD_BYTES &&
                setting.getInt(SETTING_DATA_OFFSET) == Win32.DISPLAY_OFF
    }
}
