package app.privatediary.domain

import app.privatediary.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The `.pdpkg` another app has just handed over ("open with", "share"; SPEC 5.4, phase 3f-2), until the import screen
 * takes it. Only its address, in RAM: nothing of the file is read before the diary is open, and neither a saved state
 * nor the disk ever holds it, so a killed process forgets it.
 *
 * One at a time: a newer one takes its place. A lock drops it, with one exception: opening the file brings the app to
 * the front, and that alone can lock it (the auto-lock time had passed). So a lock counts only from [arrived] on.
 */
class IncomingPackage(session: SessionManager) {
    private class Waiting(val uri: String, val arrived: Boolean)

    private val state = MutableStateFlow<Waiting?>(null)

    /** Whether one is waiting; also says so again when a newer one took its place. */
    val waiting: Flow<Boolean> = state.map { it != null }

    init {
        session.addLockListener { state.update { w -> w?.takeUnless { it.arrived } } }
    }

    fun offer(uri: String) {
        state.value = Waiting(uri, arrived = false)
    }

    /** The app is in front, and has locked itself if it had to: from now on a lock drops what is waiting. */
    fun arrived() = state.update { w ->
        // Only once: a new value each time would have [waiting] tell about it without end.
        if (w == null || w.arrived) w else Waiting(w.uri, arrived = true)
    }

    /** The address, once; null when nothing waits. */
    fun take(): String? = state.getAndUpdate { null }?.uri

    /** The diary it was meant for is gone. */
    fun forget() {
        state.value = null
    }
}
