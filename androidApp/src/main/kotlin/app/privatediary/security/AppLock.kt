package app.privatediary.security

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.privatediary.domain.AutosaveRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** Background timeout on the monotonic clock (SPEC 6.6, your requirement 3): no wall-clock time. */
class AutoLockTimer(private val clock: MonotonicClock, var timeoutMs: Long = DEFAULT_TIMEOUT_MS) {
    private var backgroundSinceMs: Long? = null

    fun onBackground() {
        backgroundSinceMs = clock.elapsedRealtimeMs()
    }

    fun onForeground() {
        backgroundSinceMs = null
    }

    fun shouldLockOnForeground(): Boolean {
        val since = backgroundSinceMs ?: return false
        return clock.elapsedRealtimeMs() - since >= timeoutMs
    }

    companion object {
        /** SPEC 4.15 default, until the chosen time is read (LockSettings). */
        const val DEFAULT_TIMEOUT_MS = 30_000L
    }
}

/**
 * Locks the session (SPEC 6.6) when the screen turns off (at once), when the app has been in the background longer
 * than the timeout, and through the lock button (which calls [SessionManager.lock] directly).
 *
 * The timeout (SPEC 4.15) is never extended, whatever put the app in the background: "at once" also locks while a
 * picker of Android is open, so nothing can be picked then (owner, 2026-12-16). The setting says so when it is chosen.
 */
class AppLock(
    private val session: SessionManager,
    clock: MonotonicClock,
    private val autosave: AutosaveRegistry,
    /** The chosen time, in seconds. */
    private val timeoutSec: Flow<Int> = emptyFlow(),
) : DefaultLifecycleObserver {
    private val timer = AutoLockTimer(clock)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var backgroundJob: Job? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) session.lock()
        }
    }

    fun register(app: Application) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        followSetting()
        // System broadcast; NOT_EXPORTED so no other app can send it to us (SPEC 9.1, T3).
        ContextCompat.registerReceiver(
            app,
            screenOff,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    internal fun followSetting() {
        scope.launch { timeoutSec.collect { setTimeoutMs(it * MS_PER_SECOND) } }
    }

    /** The setting and the tests change the timeout; the default is 30 s. */
    fun setTimeoutMs(ms: Long) {
        timer.timeoutMs = ms
    }

    override fun onStop(owner: LifecycleOwner) {
        // SPEC 4.4: always save when the app goes to the background (off the main thread).
        scope.launch(Dispatchers.IO) { autosave.flushAll() }
        timer.onBackground()
        backgroundJob?.cancel()
        // Lock while still in the background, so the DEK does not stay in RAM. The check on return (onStart) uses
        // elapsedRealtime and covers deep sleep, during which this delay may not run.
        backgroundJob = scope.launch {
            delay(timer.timeoutMs)
            if (timer.shouldLockOnForeground()) session.lock()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        backgroundJob?.cancel()
        if (timer.shouldLockOnForeground()) session.lock()
        timer.onForeground()
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
    }
}
