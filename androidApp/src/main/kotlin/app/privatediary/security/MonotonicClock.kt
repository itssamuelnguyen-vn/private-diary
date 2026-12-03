package app.privatediary.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * The only time source of the lock logic (SPEC 4.2, 6.6). There is deliberately no wall-clock time here: the user
 * can change the system clock, but not `elapsedRealtime` (which also counts deep sleep).
 */
interface MonotonicClock {
    /** `SystemClock.elapsedRealtime()`: restarts near 0 after a reboot. */
    fun elapsedRealtimeMs(): Long

    /** `Settings.Global.BOOT_COUNT`, to recognise a reboot; null if the device does not report it. */
    fun bootCount(): Int?
}

class AndroidMonotonicClock(context: Context) : MonotonicClock {
    private val resolver = context.applicationContext.contentResolver

    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()

    override fun bootCount(): Int? =
        Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, NO_BOOT_COUNT).takeIf { it != NO_BOOT_COUNT }

    private companion object {
        const val NO_BOOT_COUNT = -1
    }
}
