package app.privatediary.desktop.security

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Locks the [session] after [idleTimeoutMs] without user input (default 5 minutes), and at once on a Windows
 * session lock, on sleep and when the display turns off (SPEC 5.5, 9.2). Idle time is measured on [clock]
 * (monotonic) from the later of the last input and the unlock. The UI calls [onUserActivity] on every key or mouse
 * event and drives [tick] (see [startTicking]).
 */
class AutoLock(
    private val session: DesktopSession,
    private val clock: MonotonicClock,
    val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
) {
    private var lastActivityMs = clock.nowMs()

    init {
        session.addUnlockListener { onUserActivity() }
    }

    @Synchronized
    fun onUserActivity() {
        lastActivityMs = clock.nowMs()
    }

    /** Locks the session if it is unlocked and idle for [idleTimeoutMs] or longer. */
    fun tick() {
        val idle = synchronized(this) { clock.nowMs() - lastActivityMs >= idleTimeoutMs }
        if (idle && session.state.value == SessionState.UNLOCKED) session.lock(LockReason.IDLE)
    }

    /** Locks at once, also when already locked (cancels an unlock in progress). */
    fun onSystemEvent(event: SystemEvent) {
        val reason = when (event) {
            SystemEvent.SESSION_LOCKED -> LockReason.WINDOWS_SESSION_LOCKED
            SystemEvent.SUSPEND -> LockReason.SLEEP
            SystemEvent.DISPLAY_OFF -> LockReason.DISPLAY_OFF
        }
        session.lock(reason)
    }

    /** Starts listening to [source]; close the result to stop. */
    fun attach(source: SystemEventSource): AutoCloseable = source.start(::onSystemEvent)

    /** Calls [tick] every [periodMs] on [scheduler] until the result is closed. */
    fun startTicking(scheduler: ScheduledExecutorService, periodMs: Long = DEFAULT_TICK_MS): AutoCloseable {
        val task = scheduler.scheduleWithFixedDelay(::tick, periodMs, periodMs, TimeUnit.MILLISECONDS)
        return AutoCloseable { task.cancel(false) }
    }

    companion object {
        /** SPEC 5.5: 5 minutes without input. */
        const val DEFAULT_IDLE_TIMEOUT_MS: Long = 5 * 60_000L
        const val DEFAULT_TICK_MS: Long = 1_000L
    }
}
