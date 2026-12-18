package app.privatediary.desktop.security.windows

import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import java.awt.Rectangle
import java.awt.Window
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * The Windows 11 file dialogs (docs/design/desktop-ui.md section 8, SPEC 5.5) against the real COM objects: the
 * options the owner asked for, and a real dialog shown modal to an app window, closed by the test like a user
 * pressing Esc. The dialog is not an AWT window, so the app's AWT listener never sees it and no JAWT error ("Can't
 * get drawing surface lock") can happen. The dialog appears on screen for a moment while the test runs.
 */
class WindowsFileDialogTest {
    @BeforeTest
    fun onlyOnWindowsDesktop() = assumeWindowsDesktop()

    private fun has(options: Int, flags: Int) = options and flags == flags

    @Test
    fun `the open dialog is file system only, never changes directory and adds nothing to Recent`() = runBlocking {
        val options = WindowsFileDialog.withConfiguredDialog(save = false) { WindowsFileDialog.optionsOf(it) }
        assertTrue(has(options, WindowsFileDialog.OPEN_OPTIONS), "options 0x%08X".format(options))
        assertTrue(has(options, WindowsFileDialog.COMMON_OPTIONS))
    }

    @Test
    fun `the save dialog does not ask before replacing (the app refuses itself) and keeps the default name`() =
        runBlocking {
        val (options, name) = WindowsFileDialog.withConfiguredDialog(save = true) {
            WindowsFileDialog.optionsOf(it) to WindowsFileDialog.fileNameOf(it)
        }
        assertTrue(has(options, WindowsFileDialog.SAVE_OPTIONS), "options 0x%08X".format(options))
        // 7d-D K12: no "Replace?" question that the app then overrides.
        kotlin.test.assertFalse(has(options, WindowsFileDialog.FOS_OVERWRITEPROMPT), "options 0x%08X".format(options))
        assertEquals("name.test", name)
    }

    @Test
    fun `what the dialog was given survives garbage collection while the dialog lives`() = runBlocking {
        // Review phase-5c-ui #4: title, file types and file name are buffers the caller owns until Release.
        val (options, name) = WindowsFileDialog.withConfiguredDialog(save = true) {
            repeat(GC_ROUNDS) { System.gc() }
            WindowsFileDialog.optionsOf(it) to WindowsFileDialog.fileNameOf(it)
        }
        assertTrue(has(options, WindowsFileDialog.SAVE_OPTIONS))
        assertEquals("name.test", name)
    }

    @Test
    fun `native arguments are laid out as Windows expects and freed explicitly`() {
        val args = WindowsFileDialog.NativeArgs()
        val title = args.wide("Ảnh ặ")
        assertEquals("Ảnh ặ", title.getWideString(0))
        val table = args.filterSpec("Ảnh", "*.png;*.jpg")
        assertEquals("Ảnh", table.getPointer(0).getWideString(0))
        assertEquals("*.png;*.jpg", table.getPointer(Native.POINTER_SIZE.toLong()).getWideString(0))
        val out = args.pointerOut()
        assertEquals(null, out.getPointer(0), "out-parameters start zeroed")
        args.free()
        for (block in listOf(title, table, out)) assertFalse(block.valid(), "freed by free(), not left to the GC")
    }

    @Test
    fun `an open dialog is modal to the app window and Esc-like closing cancels it`() =
        showThenClose(::plainFrame) { owner -> WindowsFileDialog.pickFiles(owner, "pd-test", "Ảnh", "*.png") }

    @Test
    fun `a save dialog is modal to the app window and Esc-like closing cancels it`() =
        showThenClose(::plainFrame) { owner ->
            WindowsFileDialog.chooseSaveTarget(owner, "pd-test", "a.pdpkg", "Gói", "pdpkg")
        }

    @Test
    fun `a dialog owned by the app's Compose window is modal to it and opens over it`() =
        showThenClose(::composeWindow) { owner -> WindowsFileDialog.pickFiles(owner, "pd-test", "Ảnh", "*.png") }

    private fun plainFrame(): Window = JFrame("pd-file-dialog-test").apply {
        setBounds(OWNER_X, OWNER_Y, OWNER_WIDTH, OWNER_HEIGHT)
        isVisible = true
    }

    /** The app's kind of window (Main.kt), away from the screen's top-left corner. */
    private fun composeWindow(): Window = ComposeWindow().apply {
        setBounds(OWNER_X, OWNER_Y, OWNER_WIDTH, OWNER_HEIGHT)
        isVisible = true
    }

    /**
     * Shows a dialog owned by a real AWT window with the app's global capture listener installed, waits for it on
     * the COM thread, checks the owner is disabled while it is open and the dialog opens over it, closes it (WM_CLOSE,
     * as Esc does), and checks: cancelled, owner enabled again, the listener saw no other window, no uncaught error.
     * Every wait is bounded: [show] runs outside this runBlocking, so a dialog that never closes fails the test
     * instead of hanging the whole run (CI, 2026-12-06); whatever happened, the test closes any dialog still open
     * until [show] returns, so the COM thread is free for the next tests.
     */
    private fun showThenClose(window: () -> Window, show: suspend (HWND?) -> WindowsFileDialog.Outcome) = runBlocking {
        val seen = CopyOnWriteArrayList<Window>()
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        val listener = onEdt { WindowsDisplayAffinity.installForAllWindows { w, _ -> seen += w } }
        val frame = onEdt { window() }
        var dialog: HWND? = null
        // Not a child of runBlocking, which would wait for a Show that never returns.
        val shows = CoroutineScope(Dispatchers.IO)
        var result: Deferred<WindowsFileDialog.Outcome>? = null
        try {
            val owner = checkNotNull(onEdt { WindowsDisplayAffinity.hwndOf(frame) }) { "no handle for the owner" }
            assertEquals(owner, User32.INSTANCE.GetAncestor(owner, WinUser.GA_ROOT), "the owner is a top-level window")
            val shown = shows.async { show(owner) }
            result = shown
            assertTrue(eventually(timeoutMs = 15_000) { findDialog().also { dialog = it } != null }, "no dialog")
            assertTrue(eventually { !User32.INSTANCE.IsWindowEnabled(owner) }, "the app window must be disabled")
            // Windows places the dialog at the owner's top-left corner, under its title bar (measured 2026-12-06).
            val ownerRect = rectOf(owner)
            val dialogRect = rectOf(checkNotNull(dialog))
            assertTrue(ownerRect.contains(dialogRect.location), "dialog $dialogRect is not over its owner $ownerRect")
            // A WM_CLOSE that comes while the dialog is still starting up can be dropped (seen on CI): post it again
            // until Show returns.
            assertTrue(closeUntilReturned(shown), "the dialog did not close")
            assertEquals(WindowsFileDialog.Outcome.Cancelled, shown.await())
            assertTrue(eventually { User32.INSTANCE.IsWindowEnabled(owner) })
            onEdt { }
            assertTrue(seen.all { it === frame }, "the listener saw another window: ${seen.map { it.javaClass.name }}")
            assertTrue(uncaught.isEmpty(), "uncaught: ${uncaught.map { it.javaClass.name }}")
        } finally {
            // A dialog still open would block the COM thread for every later test: close it whatever happened.
            result?.let { closeUntilReturned(it) }
            shows.cancel()
            onEdt { frame.dispose() }
            listener.close()
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    private fun rectOf(hwnd: HWND): Rectangle {
        val rect = WinDef.RECT()
        check(User32.INSTANCE.GetWindowRect(hwnd, rect)) { "GetWindowRect failed" }
        return rect.toRectangle()
    }

    /**
     * Posts WM_CLOSE (as Esc does) to any dialog of the COM thread until [show] has returned, for a bounded time;
     * true when it has.
     */
    private fun closeUntilReturned(show: Deferred<*>): Boolean =
        eventually(timeoutMs = CLOSE_TIMEOUT_MS) {
            if (!show.isCompleted) findDialog()?.let(::postClose)
            show.isCompleted
        }

    private fun postClose(dialog: HWND) {
        User32.INSTANCE.PostMessage(dialog, WinUser.WM_CLOSE, WPARAM(0), LPARAM(0))
    }

    /** The visible dialog window (class #32770) of the COM thread, if any. */
    private fun findDialog(): HWND? {
        var found: HWND? = null
        User32.INSTANCE.EnumThreadWindows(WindowsFileDialog.comThreadId, { hwnd, _ ->
            val name = CharArray(64)
            val length = User32.INSTANCE.GetClassName(hwnd, name, name.size)
            if (String(name, 0, length) == "#32770" && User32.INSTANCE.IsWindowVisible(hwnd)) found = hwnd
            found == null
        }, null)
        return found
    }

    /** Runs [block] on the AWT event thread; fails instead of waiting forever if that thread is stuck. */
    private fun <T> onEdt(block: () -> T): T {
        val task = FutureTask(block)
        SwingUtilities.invokeLater(task)
        return try {
            task.get(CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private companion object {
        const val GC_ROUNDS = 3
        const val CLOSE_TIMEOUT_MS = 15_000L
        const val OWNER_X = 300
        const val OWNER_Y = 200
        const val OWNER_WIDTH = 1000
        const val OWNER_HEIGHT = 700
    }
}
