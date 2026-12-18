package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.DevCapture
import com.sun.jna.Native
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.IntByReference
import java.awt.AWTEvent
import java.awt.FileDialog
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.HierarchyEvent
import java.awt.event.WindowEvent

/**
 * Keeps every window of the app out of screenshots and screen recordings (SPEC 5.5, 9.2, T7):
 * `SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE)`, or `WDA_MONITOR` (black instead of hidden) on Windows
 * versions before 10 2004. [installForAllWindows] applies it to every AWT window as soon as it gets a native handle
 * (before it is shown) and again when it opens, so windows made by libraries are covered too.
 */
object WindowsDisplayAffinity {
    /**
     * Protects [window] (it must have a native peer: displayable). Returns the affinity now in effect:
     * [Win32.WDA_EXCLUDEFROMCAPTURE], [Win32.WDA_MONITOR], or [Win32.WDA_NONE] when Windows refused both (or not on
     * Windows). [allowCapture] (a development run only, [DevCapture]) leaves the window capturable: [Win32.WDA_NONE].
     */
    fun protect(window: Window, allowCapture: Boolean = DevCapture.allowed): Int {
        val hwnd = hwndOf(window) ?: return Win32.WDA_NONE
        val user32 = User32Ext.INSTANCE
        return when {
            allowCapture -> {
                user32.SetWindowDisplayAffinity(hwnd, Win32.WDA_NONE)
                Win32.WDA_NONE
            }
            user32.SetWindowDisplayAffinity(hwnd, Win32.WDA_EXCLUDEFROMCAPTURE) -> Win32.WDA_EXCLUDEFROMCAPTURE
            user32.SetWindowDisplayAffinity(hwnd, Win32.WDA_MONITOR) -> Win32.WDA_MONITOR
            else -> Win32.WDA_NONE
        }
    }

    /** The affinity Windows reports for [window] (`GetWindowDisplayAffinity`), or null if it cannot be read. */
    fun current(window: Window): Int? {
        val hwnd = hwndOf(window) ?: return null
        val out = IntByReference()
        return if (User32Ext.INSTANCE.GetWindowDisplayAffinity(hwnd, out)) out.value else null
    }

    /**
     * Applies [protect] to every window of this process when it becomes displayable and when it opens; [onResult]
     * gets each window's affinity (to warn when it is [Win32.WDA_NONE]). Close the result to stop.
     */
    fun installForAllWindows(onResult: (Window, Int) -> Unit = { _, _ -> }): AutoCloseable {
        if (!DesktopPlatform.isWindows) return AutoCloseable { }
        val listener = AWTEventListener { event ->
            val window = when {
                event is WindowEvent && event.id == WindowEvent.WINDOW_OPENED -> event.window
                event is HierarchyEvent && event.isDisplayabilityChange() -> event.changed as? Window
                else -> null
            }
            // Every window but a file dialog (not protected on purpose, hwndOf) reports: one whose handle cannot be had
            // is reported unprotected, never skipped in silence (review PR #154 T2).
            if (window != null && window.isDisplayable && window !is FileDialog) onResult(window, protect(window))
        }
        val toolkit = Toolkit.getDefaultToolkit()
        toolkit.addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK or AWTEvent.HIERARCHY_EVENT_MASK)
        Window.getWindows().filter { it.isDisplayable && it !is FileDialog }.forEach { onResult(it, protect(it)) }
        return AutoCloseable { toolkit.removeAWTEventListener(listener) }
    }

    private fun HierarchyEvent.isDisplayabilityChange(): Boolean =
        id == HierarchyEvent.HIERARCHY_CHANGED && (changeFlags and HierarchyEvent.DISPLAYABILITY_CHANGED.toLong()) != 0L

    /**
     * The native handle of [window], through JAWT; null when it cannot be had that way. A [FileDialog] is the native
     * Windows dialog, with no drawing surface: JAWT throws java.lang.Error ("Can't get drawing surface lock") for it.
     * That error came out of the global listener inside FileDialog.addNotify and closed the app (2026-12-05); it must
     * never reach AWT's event dispatch. The file dialog is therefore not excluded from capture (it shows file names
     * only, SPEC 9.2). Also used for the title bar colour ([WindowsTheme]).
     */
    internal fun hwndOf(window: Window): HWND? {
        if (!DesktopPlatform.isWindows || !window.isDisplayable || window is FileDialog) return null
        return try {
            Native.getWindowPointer(window)?.let(::HWND)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Error) { // JNA reports JAWT failures as Error
            if (expected is VirtualMachineError) throw expected
            null
        }
    }
}
