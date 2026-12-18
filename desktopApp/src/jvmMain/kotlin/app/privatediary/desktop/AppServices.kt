package app.privatediary.desktop

import app.privatediary.desktop.ui.Strings
import app.privatediary.desktop.ui.LanguagePreferenceStore
import app.privatediary.desktop.outbox.DeviceNames
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.security.AutoLock
import app.privatediary.desktop.security.AwtSensitiveClipboard
import app.privatediary.desktop.security.DevCapture
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DataDirectoryException
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.FileOps
import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.desktop.security.ProtectionGap
import app.privatediary.desktop.security.ProtectionStatus
import app.privatediary.desktop.security.RefusingClipboard
import app.privatediary.desktop.security.SensitiveClipboard
import app.privatediary.desktop.security.WindowsAccountKey
import app.privatediary.desktop.security.windows.DesktopPlatform
import app.privatediary.desktop.security.windows.Win32
import app.privatediary.desktop.security.windows.WindowsClipboard
import app.privatediary.desktop.security.windows.WindowsDisplayAffinity
import app.privatediary.desktop.security.windows.WindowsDpapi
import app.privatediary.desktop.security.windows.WindowsFileOps
import app.privatediary.desktop.security.windows.WindowsMessageWindow
import app.privatediary.desktop.security.windows.WindowsSystemEventSource
import app.privatediary.desktop.security.windows.WindowsSystemTheme
import app.privatediary.desktop.ui.AppEnvironment
import app.privatediary.desktop.ui.theme.SystemTheme
import app.privatediary.desktop.ui.theme.ThemeController
import app.privatediary.desktop.ui.theme.ThemePreferenceStore
import app.privatediary.shared.crypto.keyfile.FileRename
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.util.concurrent.Executors

/**
 * The platform services of the running app, started before any window (SPEC 5.5, 9.2): capture exclusion for every
 * window, the hidden message window (Win+L, sleep, display off, clipboard owner), the sensitive clipboard, DPAPI,
 * durable renames, the session and auto-lock (idle time from every key and mouse event), Windows' light/dark mode.
 * [close] stops them.
 */
class AppServices private constructor() : AutoCloseable {
    /** Review 7e-D L7: what could not be turned on is shown on every screen. */
    val protection = ProtectionStatus()
    private val capture = WindowsDisplayAffinity.installForAllWindows { _, affinity ->
        if (affinity == Win32.WDA_NONE && !DevCapture.allowed) protection.report(ProtectionGap.CAPTURE)
    }
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "app-timers").apply { isDaemon = true }
    }
    private val messages = WindowsMessageWindow.start()
    private val windows = DesktopPlatform.isWindows
    private val clock = MonotonicClock.SYSTEM

    val clipboard: SensitiveClipboard = when {
        messages != null -> WindowsClipboard(messages, scheduler)
        // On Windows without the owner window: refuse rather than copy without the history and cloud markers (L7).
        windows -> RefusingClipboard().also {
            protection.report(ProtectionGap.CLIPBOARD)
            protection.report(ProtectionGap.LOCK_EVENTS)
        }
        else -> AwtSensitiveClipboard(scheduler)
    }
    val session = DesktopSession()
    private val autoLock = AutoLock(session, clock)
    private val eventSource = messages?.let { WindowsSystemEventSource(it) }
    private val events = eventSource?.let { autoLock.attach(it) }.also {
        if (eventSource != null && !eventSource.registered) protection.report(ProtectionGap.LOCK_EVENTS)
    }
    private val ticking = autoLock.startTicking(scheduler)
    private val windowsTheme = messages?.let { WindowsSystemTheme(it) }
    private val systemTheme: SystemTheme = windowsTheme ?: SystemTheme.Fixed()
    private val activity = AWTEventListener { autoLock.onUserActivity() }

    init {
        Toolkit.getDefaultToolkit().addAWTEventListener(
            activity,
            AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK,
        )
    }

    /** What the screens need; Windows parts where available, plain JVM parts elsewhere. */
    fun environment(): AppEnvironment {
        val fileOps = if (windows) WindowsFileOps else FileOps.SYSTEM
        val rename = if (windows) WindowsFileOps.rename else FileRename.ATOMIC
        val accountKey = if (windows) WindowsDpapi() else WindowsAccountKey.NONE
        val dataDirectory = locateDataDirectory()
        val themeFile = dataDirectory?.root?.resolve(ThemePreferenceStore.FILE_NAME)
        val language = LanguagePreferenceStore(dataDirectory?.root?.resolve(LanguagePreferenceStore.FILE_NAME), fileOps)
        // Before any window exists: every screen is drawn in the chosen language (Vietnamese by default).
        Strings.use(language.read())
        return AppEnvironment(
            dataDirectory = dataDirectory,
            session = session,
            vaultFactory = { lock ->
                DesktopVault(
                    lock, session, clock, options = OutboxOptions(files = fileOps), accountKey = accountKey,
                    keyfileRename = rename,
                )
            },
            clipboard = clipboard,
            protection = protection,
            clock = clock,
            defaultDeviceName = defaultDeviceName(),
            language = language,
            theme = ThemeController(ThemePreferenceStore(themeFile, fileOps), systemTheme),
        )
    }

    override fun close() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(activity)
        listOfNotNull(events, ticking, windowsTheme, capture, messages).forEach { it.close() }
        clipboard.clearIfOurs()
        scheduler.shutdownNow()
    }

    companion object {
        fun start(): AppServices = AppServices()

        private fun locateDataDirectory(): DataDirectory? = try {
            DataDirectory.locate()
        } catch (expected: DataDirectoryException.NoLocalAppData) {
            null
        }

        /** SPEC 6.5: the computer name by default, or "PC" when it is not a valid device name. */
        private fun defaultDeviceName(): String =
            System.getenv("COMPUTERNAME")?.takeIf { DeviceNames.normalize(it) != null } ?: DeviceNames.FALLBACK
    }
}
