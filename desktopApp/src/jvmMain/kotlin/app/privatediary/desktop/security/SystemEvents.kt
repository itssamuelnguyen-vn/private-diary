package app.privatediary.desktop.security

/** Operating-system events that lock the desktop app at once (SPEC 5.5, 9.2). */
enum class SystemEvent {
    /** The Windows session was locked (Win+L; `WTS_SESSION_LOCK` through `WTSRegisterSessionNotification`). */
    SESSION_LOCKED,

    /** The machine is going to sleep or hibernate (`PBT_APMSUSPEND`). */
    SUSPEND,

    /**
     * The display turned off (`GUID_CONSOLE_DISPLAY_STATE` = 0). On Modern Standby laptops `PBT_APMSUSPEND` may come
     * late or not at all, so this is the earliest reliable sign that the user walked away (like `ACTION_SCREEN_OFF`
     * on Android, SPEC 6.6). Phase 5c, approved by the owner.
     */
    DISPLAY_OFF,
}

/**
 * Where [SystemEvent]s come from. On Windows: `security.windows.WindowsSystemEventSource` (JNA, window messages of a
 * hidden window); tests use a fake.
 * [start] begins delivering events to the listener, on any thread, until the returned handle is closed.
 */
fun interface SystemEventSource {
    fun start(listener: (SystemEvent) -> Unit): AutoCloseable
}
