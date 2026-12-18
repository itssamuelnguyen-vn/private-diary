package app.privatediary.desktop.security.windows

import java.awt.GraphicsEnvironment
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue

/** These tests call the real Win32 API: skipped (not failed) on other systems. */
internal fun assumeWindows() = assumeTrue("Windows only", DesktopPlatform.isWindows)

/** Real windows need a desktop session (not headless). */
internal fun assumeWindowsDesktop() {
    assumeWindows()
    assumeFalse("Needs a desktop session", GraphicsEnvironment.isHeadless())
}

/**
 * The real clipboard can be opened. A locked workstation refuses it to every program (`OpenClipboard`: access denied),
 * so the clipboard tests are skipped, not failed, while the laptop is locked; CI runs them on an unlocked desktop.
 */
internal fun assumeClipboardReachable() {
    val open = eventually { User32Ext.INSTANCE.OpenClipboard(null) }
    if (open) User32Ext.INSTANCE.CloseClipboard()
    assumeTrue("The clipboard cannot be opened (is the workstation locked?)", open)
}

/** Polls [condition] every 20 ms for at most [timeoutMs]. */
internal fun eventually(timeoutMs: Long = 3_000, condition: () -> Boolean): Boolean {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < end) {
        if (condition()) return true
        Thread.sleep(20)
    }
    return condition()
}
