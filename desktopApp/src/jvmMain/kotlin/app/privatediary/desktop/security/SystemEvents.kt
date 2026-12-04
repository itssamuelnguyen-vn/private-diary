package app.privatediary.desktop.security

/** Operating-system events that lock the desktop app at once (SPEC 5.5, 9.2). */
enum class SystemEvent {
    /** The Windows session was locked (Win+L; `WTS_SESSION_LOCK` through `WTSRegisterSessionNotification`). */
    SESSION_LOCKED,

    /** The machine is going to sleep or hibernate (`PBT_APMSUSPEND`). */
    SUSPEND,
}

/**
 * Where [SystemEvent]s come from. The Windows implementation (JNA, window messages) is phase 5c; tests use a fake.
 * [start] begins delivering events to the listener, on any thread, until the returned handle is closed.
 */
fun interface SystemEventSource {
    fun start(listener: (SystemEvent) -> Unit): AutoCloseable
}
