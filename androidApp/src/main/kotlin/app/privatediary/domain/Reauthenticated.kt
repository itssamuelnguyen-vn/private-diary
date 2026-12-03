package app.privatediary.domain

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Proof that the current password was just typed again and checked through the attempt limit (review finding 2,
 * SPEC 6.3): required to add a new credential (the fingerprint slot). Issued by [UnlockInteractor.reauthenticate],
 * or once by onboarding right after the password was created. Single use: spent when the slot is written, so a
 * cancelled BiometricPrompt can be retried without typing the password again.
 */
class Reauthenticated internal constructor() {
    private val unused = AtomicBoolean(true)

    val isUnused: Boolean get() = unused.get()

    /** True the first time only. */
    fun consume(): Boolean = unused.getAndSet(false)
}
