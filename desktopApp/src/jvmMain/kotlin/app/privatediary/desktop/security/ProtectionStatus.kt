package app.privatediary.desktop.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A Windows protection of SPEC 9.2 that could not be turned on. */
enum class ProtectionGap {
    /** A window could not be kept out of screenshots (`SetWindowDisplayAffinity` refused). */
    CAPTURE,

    /** No lock on Win+L or sleep: the session or power notifications could not be registered. */
    LOCK_EVENTS,

    /** Copies could not be kept out of the clipboard history: the clipboard owner window is missing. */
    CLIPBOARD,
}

/**
 * Review 7e-D L7: a protection that fails is never silent. The platform services report what they could not turn on;
 * every screen shows a fixed warning while any is missing (restarting the app usually brings it back).
 */
class ProtectionStatus {
    private val mutableGaps = MutableStateFlow<Set<ProtectionGap>>(emptySet())

    /** The protections not on now; empty normally. */
    val gaps: StateFlow<Set<ProtectionGap>> = mutableGaps.asStateFlow()

    fun report(gap: ProtectionGap) = mutableGaps.update { it + gap }
}
