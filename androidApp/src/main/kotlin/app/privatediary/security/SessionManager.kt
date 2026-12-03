package app.privatediary.security

import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SessionState { Locked, Unlocked }

class SessionLockedException : IllegalStateException("The app is locked")

/**
 * Holds the DEK while the app is unlocked (SPEC 6.6). Locking wipes it ([wipe] = zero fill) and runs the lock
 * listeners (later phases: save the draft, close Room, clear the Coil cache, cancel sync).
 *
 * The DEK never leaves this class except inside [withDek]; [lock] waits for a running [withDek] to finish, so the
 * array is never wiped while an operation (e.g. wrapping the DEK for the fingerprint slot) is using it.
 *
 * Every [lock] increments a generation counter, even when the session is already locked (review finding 3): an
 * unlock captures [lockGeneration] before Argon2id or BiometricPrompt, and [open] refuses (and wipes the DEK) if a
 * lock happened in between, e.g. the screen was turned off while the KDF was running.
 */
class SessionManager {
    private val guard = Any()
    private var dek: ByteArray? = null
    private var generation = 0L
    private val listeners = mutableListOf<() -> Unit>()
    private val mutableState = MutableStateFlow(SessionState.Locked)

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** Capture this before a slow unlock step and pass it to [open]. */
    fun lockGeneration(): Long = synchronized(guard) { generation }

    /**
     * Takes ownership of [newDek]: it is wiped when the session locks. Returns false, wipes [newDek] and stays
     * locked if [lock] was called after [sinceGeneration] was captured.
     */
    fun open(newDek: ByteArray, sinceGeneration: Long): Boolean = synchronized(guard) {
        if (generation != sinceGeneration) {
            newDek.wipe()
            return false
        }
        if (dek !== newDek) dek?.wipe()
        dek = newDek
        mutableState.value = SessionState.Unlocked
        true
    }

    fun <T> withDek(block: (ByteArray) -> T): T = synchronized(guard) {
        block(dek ?: throw SessionLockedException())
    }

    /** Wipes the DEK and runs the lock listeners, also when already locked (a lock event during onboarding). */
    fun lock() {
        val toNotify = synchronized(guard) {
            generation++
            dek?.wipe()
            dek = null
            mutableState.value = SessionState.Locked
            listeners.toList()
        }
        toNotify.forEach { it() }
    }

    fun addLockListener(listener: () -> Unit) = synchronized(guard) { listeners += listener }

    fun removeLockListener(listener: () -> Unit) = synchronized(guard) { listeners -= listener }
}
