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

/** Polls [condition] every 20 ms for at most [timeoutMs]. */
internal fun eventually(timeoutMs: Long = 3_000, condition: () -> Boolean): Boolean {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < end) {
        if (condition()) return true
        Thread.sleep(20)
    }
    return condition()
}
