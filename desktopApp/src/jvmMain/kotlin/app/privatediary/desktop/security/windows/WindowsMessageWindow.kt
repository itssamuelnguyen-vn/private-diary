package app.privatediary.desktop.security.windows

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.LRESULT
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A hidden top-level window with its own message loop on a dedicated thread (SPEC 5.5, 9.2). It receives the
 * broadcasts the desktop app reacts to (`WM_WTSSESSION_CHANGE`, `WM_POWERBROADCAST`, which only top-level windows
 * get) and owns the clipboard data the app puts there. It is never shown and has no title.
 *
 * [handlers] see every message on the message thread; one that returns a value answers the message, otherwise
 * `DefWindowProc` does. A handler must not throw (an exception is dropped, nothing is logged).
 */
class WindowsMessageWindow private constructor() : AutoCloseable {
    /** A window message: return non-null to answer it. */
    fun interface Handler {
        fun onMessage(hwnd: HWND, message: Int, wParam: WPARAM, lParam: LPARAM): Long?
    }

    private val handlers = CopyOnWriteArrayList<Handler>()
    private val created = CountDownLatch(1)
    private val className = "PrivateDiaryMessageWindow" + COUNTER.incrementAndGet()
    private val instance = Kernel32.INSTANCE.GetModuleHandle(null)

    @Volatile
    private var window: HWND? = null

    // Kept in a field: JNA must not garbage-collect a callback that Windows still calls.
    private val windowProc =
        WinUser.WindowProc { hwnd, message, wParam, lParam -> dispatch(hwnd, message, wParam, lParam) }
    private val thread = Thread(::run, "win32-messages").apply { isDaemon = true }

    /** The window handle; null if the window could not be created. */
    val hwnd: HWND? get() = window

    fun addHandler(handler: Handler) {
        handlers += handler
    }

    fun removeHandler(handler: Handler) {
        handlers -= handler
    }

    /** Destroys the window and ends its message loop. */
    override fun close() {
        val h = window ?: return
        User32.INSTANCE.PostMessage(h, Win32.WM_CLOSE, WPARAM(0), LPARAM(0))
        thread.join(CLOSE_TIMEOUT_MS)
    }

    private fun run() {
        val wc = WinUser.WNDCLASSEX()
        wc.hInstance = instance
        wc.lpfnWndProc = windowProc
        wc.lpszClassName = className
        val registered = User32.INSTANCE.RegisterClassEx(wc) != null
        val h = if (registered) {
            User32.INSTANCE.CreateWindowEx(0, className, "", 0, 0, 0, 0, 0, null, null, instance, null)
        } else {
            null
        }
        window = h
        created.countDown()
        if (h == null) return
        val msg = WinUser.MSG()
        while (User32.INSTANCE.GetMessage(msg, null, 0, 0) > 0) {
            User32.INSTANCE.TranslateMessage(msg)
            User32.INSTANCE.DispatchMessage(msg)
        }
        window = null
        User32.INSTANCE.UnregisterClass(className, instance)
    }

    private fun dispatch(hwnd: HWND, message: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
        when (message) {
            Win32.WM_CLOSE -> User32.INSTANCE.DestroyWindow(hwnd)
            WM_DESTROY -> User32.INSTANCE.PostQuitMessage(0)
        }
        if (message == Win32.WM_CLOSE || message == WM_DESTROY) return LRESULT(0)
        val answer = handlers.firstNotNullOfOrNull { handler -> ask(handler, hwnd, message, wParam, lParam) }
        return answer?.let(::LRESULT) ?: User32.INSTANCE.DefWindowProc(hwnd, message, wParam, lParam)
    }

    private fun ask(handler: Handler, hwnd: HWND, message: Int, wParam: WPARAM, lParam: LPARAM): Long? = try {
        handler.onMessage(hwnd, message, wParam, lParam)
    } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) {
        // Boundary of a Windows callback: an exception must not cross into native code; nothing to keep.
        null
    }

    companion object {
        private const val WM_DESTROY = 0x0002
        private const val CREATE_TIMEOUT_MS = 5_000L
        private const val CLOSE_TIMEOUT_MS = 2_000L
        private val COUNTER = AtomicInteger()

        /** Creates the window and starts its loop; null if Windows refused (or not on Windows). */
        fun start(): WindowsMessageWindow? {
            if (!DesktopPlatform.isWindows) return null
            val window = WindowsMessageWindow()
            window.thread.start()
            window.created.await(CREATE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            return window.takeIf { it.hwnd != null }
        }
    }
}
