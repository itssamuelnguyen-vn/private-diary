package app.privatediary.desktop.security

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.IOException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * [SensitiveClipboard] where Windows is not available (1.0 ships only for Windows, SPEC 1.4): the system clipboard
 * through AWT, without history exclusion (no such API), still cleared after [clearAfterMs] if it holds our copy.
 */
class AwtSensitiveClipboard(
    private val scheduler: ScheduledExecutorService,
    private val clearAfterMs: Long = SensitiveClipboard.CLEAR_AFTER_MS,
) : SensitiveClipboard {
    private var ours: StringSelection? = null

    @Synchronized
    override fun copy(text: String): Boolean = try {
        val selection = StringSelection(text)
        Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
        ours = selection
        scheduler.schedule(::clearIfOurs, clearAfterMs, TimeUnit.MILLISECONDS)
        true
    } catch (expected: IllegalStateException) {
        false
    }

    @Synchronized
    override fun clearIfOurs() {
        val selection = ours ?: return
        try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            val current = clipboard.getContents(null)
            if (current === selection || sameText(current, selection)) {
                clipboard.setContents(StringSelection(""), null)
            }
        } catch (expected: IllegalStateException) {
            // Busy: the next lock or copy tries again.
        }
        ours = null
    }

    private fun sameText(a: java.awt.datatransfer.Transferable?, b: StringSelection): Boolean = try {
        a?.getTransferData(DataFlavor.stringFlavor) == b.getTransferData(DataFlavor.stringFlavor)
    } catch (expected: UnsupportedFlavorException) {
        false
    } catch (expected: IOException) {
        false
    }
}
