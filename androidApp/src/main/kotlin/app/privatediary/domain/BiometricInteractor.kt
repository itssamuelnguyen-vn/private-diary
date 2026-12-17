package app.privatediary.domain

import app.privatediary.security.BiometricKeyException
import app.privatediary.security.BiometricKeys
import app.privatediary.security.FailedAttempts
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.keyfile.BioSlot
import app.privatediary.shared.crypto.wipe
import javax.crypto.Cipher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Fingerprint unlock and enrolment (SPEC 6.3). BiometricPrompt itself runs in the UI ([app.privatediary.security
 * .BiometricUnlock]); this class prepares the Keystore cipher before it and finishes after it.
 *
 * Review finding 1: no Keystore or keyfile failure ever escapes as an exception from the unlock path; each one
 * becomes a result. A key that was invalidated (new fingerprint enrolled) or is missing: the `bio` slot is removed,
 * the user must enter the password and is invited to enable the fingerprint again. Any other failure keeps the slot,
 * reports an error code, and stops the prompt from starting by itself again in this process ([failedThisProcess]).
 * The slot can always be removed with [disable], which needs no secret (it only takes a credential away).
 *
 * Adding the slot needs a [Reauthenticated] proof (review finding 2): the current password, typed again.
 */
class BiometricInteractor(
    private val keyfiles: KeyfileGateway,
    private val crypto: KeyCrypto,
    private val keys: BiometricKeys,
    private val session: SessionManager,
    private val attempts: FailedAttempts,
) {
    sealed interface Prepared {
        /** [generation]: [SessionManager.lockGeneration] before the prompt (review finding 3). */
        class Ready(val cipher: Cipher, val slot: BioSlot, val generation: Long) : Prepared

        /** No `bio` slot: fingerprint not enabled. */
        data object NotEnabled : Prepared

        /** The key is gone or invalidated: the slot was removed; use the password, then enable again. */
        data object Invalidated : Prepared

        /** Anything else; [code] names the failure kind only ([errorCodeOf]). */
        class Failed(val code: String) : Prepared
    }

    sealed interface Finished {
        data object Unlocked : Finished

        /** The app was locked while the prompt or the unwrap ran: the DEK was wiped, the app stays locked. */
        data object Interrupted : Finished

        data object Invalidated : Finished

        class Failed(val code: String) : Finished
    }

    @Volatile
    var failedThisProcess: Boolean = false
        private set

    /** A failure the UI caught itself (e.g. BiometricPrompt threw): no automatic prompt again in this process. */
    fun markFailed() {
        failedThisProcess = true
    }

    /** True when the keyfile has a `bio` slot. An unreadable keyfile counts as "no". */
    fun isEnabled(): Boolean = try {
        keyfiles.exists() && keyfiles.read().keyfile.bio != null
    } catch (@Suppress("TooGenericExceptionCaught") ignored: Exception) { // finding 1: never crash the lock screen
        false
    }

    fun prepareUnlock(): Prepared {
        val generation = session.lockGeneration()
        return try {
            val slot = keyfiles.read().keyfile.bio ?: return Prepared.NotEnabled
            Prepared.Ready(keys.decryptCipher(slot), slot, generation)
        } catch (e: BiometricKeyException.KeyInvalidated) {
            removeInvalidated(e)
        } catch (e: BiometricKeyException.KeyMissing) {
            removeInvalidated(e)
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // finding 1: any Keystore failure
            Prepared.Failed(failed(e))
        }
    }

    /** After BiometricPrompt authorized [cipher]: unwraps the DEK and opens the session. Never throws. */
    suspend fun finishUnlock(ready: Prepared.Ready, cipher: Cipher): Finished =
        runCatching { keys.unwrapDek(cipher, ready.slot) }.fold(
            onSuccess = { dek -> openWith(dek, ready.generation) },
            onFailure = { e ->
                // finding 1: any Keystore failure is a result
                val prepared = if (e is BiometricKeyException.KeyInvalidated) removeInvalidated(e) else null
                when {
                    prepared == Prepared.Invalidated -> Finished.Invalidated
                    prepared is Prepared.Failed -> Finished.Failed(prepared.code)
                    else -> Finished.Failed(failed(e))
                }
            },
        )

    private suspend fun openWith(dek: ByteArray, generation: Long): Finished = withContext(NonCancellable) {
        val error = attempt {
            resetCounterAfterSuccess(attempts)
            keyfiles.onUnlockSucceeded(keyfiles.read())
        }
        when {
            error != null -> {
                dek.wipe() // finding 10: wipe, then report
                failedThisProcess = true
                Finished.Failed(error)
            }
            session.open(dek, generation) -> Finished.Unlocked
            else -> Finished.Interrupted
        }
    }

    /**
     * Creates a fresh Keystore key and returns the ENCRYPT cipher for BiometricPrompt (SPEC 6.3). A spent [proof]
     * throws [IllegalStateException].
     */
    fun prepareEnable(proof: Reauthenticated): Cipher {
        check(proof.isUnused) { PROOF_NEEDED }
        keys.createKey()
        return keys.encryptCipher()
    }

    /** After BiometricPrompt authorized [cipher]: wraps the session DEK and writes the `bio` slot. Spends [proof]. */
    fun finishEnable(cipher: Cipher, proof: Reauthenticated) {
        check(proof.consume()) { PROOF_NEEDED }
        val slot = session.withDek { dek -> keys.wrapDek(cipher, dek) }
        keyfiles.write(crypto.setBio(keyfiles.read().keyfile, slot))
        failedThisProcess = false
    }

    /**
     * Removes the `bio` slot, then deletes the Keystore key. Usable from the lock screen: it needs no secret.
     * Returns null on success, or an error code. Without the slot the key is useless, so a key that cannot be
     * deleted is reported but the slot stays removed.
     */
    fun disable(): String? = attempt(::removeSlot) ?: attempt(keys::deleteKey)

    private fun removeSlot() = keyfiles.write(crypto.setBio(keyfiles.read().keyfile, null))

    private fun removeInvalidated(cause: Throwable): Prepared {
        attempt(::removeSlot)?.let { error ->
            failedThisProcess = true
            return Prepared.Failed(errorCodeOf(cause) + "+" + error)
        }
        // The slot is gone, so the key is useless; a failed delete is retried by the next enable (createKey).
        attempt(keys::deleteKey)
        return Prepared.Invalidated
    }

    private fun failed(e: Throwable): String {
        failedThisProcess = true
        return errorCodeOf(e)
    }

    private companion object {
        const val PROOF_NEEDED = "the password must be typed again to enable the fingerprint"

        /** Runs [step]; returns null, or the error code of what it threw (finding 1: report, never crash). */
        private inline fun attempt(step: () -> Unit): String? = try {
            step()
            null
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // Keystore and BiometricPrompt throw many unrelated types: each becomes an error code, never a crash.
            errorCodeOf(e)
        }
    }
}
