package app.privatediary.desktop.security.windows

import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import java.awt.Window
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.async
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
    fun `the save dialog also asks before replacing a file and keeps the default name`() = runBlocking {
        val (options, name) = WindowsFileDialog.withConfiguredDialog(save = true) {
            WindowsFileDialog.optionsOf(it) to WindowsFileDialog.fileNameOf(it)
        }
        assertTrue(has(options, WindowsFileDialog.SAVE_OPTIONS), "options 0x%08X".format(options))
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
        showThenClose { owner -> WindowsFileDialog.pickFiles(owner, "pd-test", "Ảnh", "*.png") }

    @Test
    fun `a save dialog is modal to the app window and Esc-like closing cancels it`() =
        showThenClose { owner -> WindowsFileDialog.chooseSaveTarget(owner, "pd-test", "a.pdpkg", "Gói", "pdpkg") }

    /**
     * Shows a dialog owned by a real AWT window with the app's global capture listener installed, waits for it on
     * the COM thread, checks the owner is disabled while it is open, closes it (WM_CLOSE, as Esc does), and checks:
     * cancelled, owner enabled again, the listener saw no other window, no uncaught error.
     */
    private fun showThenClose(show: suspend (HWND?) -> WindowsFileDialog.Outcome) = runBlocking {
        val seen = CopyOnWriteArrayList<Window>()
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        val listener = onEdt { WindowsDisplayAffinity.installForAllWindows { w, _ -> seen += w } }
        val frame = onEdt { JFrame("pd-file-dialog-test").apply { setSize(300, 200) ; isVisible = true } }
        try {
            val owner = checkNotNull(onEdt { WindowsDisplayAffinity.hwndOf(frame) })
            val result = async(kotlinx.coroutines.Dispatchers.IO) { show(owner) }
            var dialog: HWND? = null
            assertTrue(eventually(timeoutMs = 15_000) { findDialog().also { dialog = it } != null }, "no dialog")
            assertFalse(User32.INSTANCE.IsWindowEnabled(owner), "the app window must be disabled while it is open")
            User32.INSTANCE.PostMessage(dialog, WinUser.WM_CLOSE, WPARAM(0), LPARAM(0))
            assertEquals(WindowsFileDialog.Outcome.Cancelled, result.await())
            assertTrue(eventually { User32.INSTANCE.IsWindowEnabled(owner) })
            onEdt { }
            assertTrue(seen.all { it === frame }, "the listener saw another window: ${seen.map { it.javaClass.name }}")
            assertTrue(uncaught.isEmpty(), "uncaught: ${uncaught.map { it.javaClass.name }}")
        } finally {
            onEdt { frame.dispose() }
            listener.close()
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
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

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private companion object {
        const val GC_ROUNDS = 3
    }
}
