package app.privatediary.desktop.security.windows

import java.util.Locale

/** Which operating system the app runs on. 1.0 is tested on Windows only (SPEC 1.4); elsewhere Win32 parts are off. */
object DesktopPlatform {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).startsWith("windows")
}
