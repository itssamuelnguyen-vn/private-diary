package app.privatediary.ui.components

import androidx.fragment.app.FragmentActivity
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.errorCodeOf
import app.privatediary.security.BiometricUnlock
import javax.crypto.Cipher
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface BioEnableResult {
    data object Enabled : BioEnableResult

    data object Cancelled : BioEnableResult

    /** [message] from BiometricPrompt, or null for a Keystore/keyfile failure (then [code] says which kind). */
    class Failed(val message: CharSequence?, val code: String? = null) : BioEnableResult
}

/**
 * SPEC 6.3 enrolment: new Keystore key → BiometricPrompt with an ENCRYPT cipher (the key needs a fingerprint even to
 * encrypt) → wrap the session DEK → write the `bio` slot. [proof]: the password was just typed again (finding 2).
 * Never throws, except cancellation (review finding 1).
 */
suspend fun enableBiometric(
    activity: FragmentActivity,
    bio: BiometricInteractor,
    proof: Reauthenticated,
): BioEnableResult = keystoreStep { bio.prepareEnable(proof) }.fold(
    onSuccess = { cipher -> promptAndWrite(activity, bio, cipher, proof) },
    onFailure = ::failed,
)

private suspend fun promptAndWrite(
    activity: FragmentActivity,
    bio: BiometricInteractor,
    cipher: Cipher,
    proof: Reauthenticated,
): BioEnableResult {
    val outcome = try {
        BiometricUnlock.authenticate(activity, cipher)
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // finding 1: report, never crash
        return failed(e)
    }
    return when (outcome) {
        is BiometricUnlock.Outcome.Success -> keystoreStep { bio.finishEnable(outcome.cipher, proof) }
            .fold(onSuccess = { BioEnableResult.Enabled }, onFailure = ::failed)
        BiometricUnlock.Outcome.UsePassword -> BioEnableResult.Cancelled
        is BiometricUnlock.Outcome.Error -> BioEnableResult.Failed(outcome.message)
    }
}

private fun failed(e: Throwable) = BioEnableResult.Failed(null, errorCodeOf(e))

/** Runs a Keystore step on IO; every failure (Keystore, keyfile, no fingerprint enrolled...) becomes a result. */
private suspend fun <T> keystoreStep(step: () -> T): Result<T> = try {
    Result.success(withContext(Dispatchers.IO) { step() })
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // finding 1: report, never crash
    Result.failure(e)
}
