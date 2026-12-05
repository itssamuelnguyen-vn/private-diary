package app.privatediary.desktop.security.windows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/**
 * user32 functions that `jna-platform` does not map (SPEC 5.5, 9.2). Names and signatures follow the Win32 API, so
 * the detekt naming rules do not apply to them.
 */
@Suppress("FunctionNaming", "FunctionParameterNaming") // Win32 names, bound by JNA through the method name.
internal interface User32Ext : StdCallLibrary {
    fun SetWindowDisplayAffinity(hWnd: HWND, dwAffinity: Int): Boolean

    fun GetWindowDisplayAffinity(hWnd: HWND, pdwAffinity: IntByReference): Boolean

    fun RegisterPowerSettingNotification(hRecipient: HWND, powerSettingGuid: Guid.GUID, flags: Int): HANDLE?

    fun UnregisterPowerSettingNotification(handle: HANDLE): Boolean

    fun OpenClipboard(hWndNewOwner: HWND?): Boolean

    fun CloseClipboard(): Boolean

    fun EmptyClipboard(): Boolean

    fun SetClipboardData(uFormat: Int, hMem: Pointer?): Pointer?

    fun GetClipboardData(uFormat: Int): Pointer?

    fun IsClipboardFormatAvailable(format: Int): Boolean

    fun GetClipboardSequenceNumber(): Int

    companion object {
        val INSTANCE: User32Ext by lazy {
            Native.load("user32", User32Ext::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}

/** kernel32 global-memory functions for clipboard data, not mapped by `jna-platform`. */
@Suppress("FunctionNaming") // Win32 names, bound by JNA through the method name.
internal interface Kernel32Ext : StdCallLibrary {
    fun GlobalAlloc(uFlags: Int, dwBytes: Long): Pointer?

    fun GlobalLock(hMem: Pointer): Pointer?

    fun GlobalUnlock(hMem: Pointer): Boolean

    fun GlobalFree(hMem: Pointer): Pointer?

    fun GlobalSize(hMem: Pointer): Long

    companion object {
        val INSTANCE: Kernel32Ext by lazy {
            Native.load("kernel32", Kernel32Ext::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}

/** Win32 constants used by the desktop app. */
internal object Win32 {
    const val WDA_NONE = 0x0
    const val WDA_MONITOR = 0x1
    const val WDA_EXCLUDEFROMCAPTURE = 0x11

    const val WM_POWERBROADCAST = 0x0218
    const val WM_WTSSESSION_CHANGE = 0x02B1
    const val WM_CLOSE = 0x0010
    const val WM_APP = 0x8000

    const val PBT_APMSUSPEND = 0x0004
    const val PBT_POWERSETTINGCHANGE = 0x8013
    const val WTS_SESSION_LOCK = 0x7
    const val NOTIFY_FOR_THIS_SESSION = 0
    const val DEVICE_NOTIFY_WINDOW_HANDLE = 0

    /** GUID_CONSOLE_DISPLAY_STATE: data is a DWORD, 0 = off, 1 = on, 2 = dimmed. */
    const val GUID_CONSOLE_DISPLAY_STATE = "{6FE69556-704A-47A0-8F24-C28D936FDA47}"
    const val DISPLAY_OFF = 0

    const val CF_UNICODETEXT = 13
    const val GMEM_MOVEABLE = 0x0002

    const val MOVEFILE_REPLACE_EXISTING = 0x1
    const val MOVEFILE_WRITE_THROUGH = 0x8

    const val CRYPTPROTECT_UI_FORBIDDEN = 0x1

    const val WM_SETTINGCHANGE = 0x001A

    /** DWMWA_USE_IMMERSIVE_DARK_MODE (Windows 10 20H1 and later); 19 before that. */
    const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    const val DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19
}

/** dwmapi: the dark title bar of a window (docs/design/desktop-ui.md section 1). Not mapped by `jna-platform`. */
@Suppress("FunctionNaming", "FunctionParameterNaming") // Win32 names, bound by JNA through the method name.
internal interface Dwmapi : StdCallLibrary {
    /** Returns an HRESULT (0 = S_OK). */
    fun DwmSetWindowAttribute(hwnd: HWND, dwAttribute: Int, pvAttribute: IntByReference, cbAttribute: Int): Int

    companion object {
        val INSTANCE: Dwmapi by lazy { Native.load("dwmapi", Dwmapi::class.java, W32APIOptions.DEFAULT_OPTIONS) }
    }
}
