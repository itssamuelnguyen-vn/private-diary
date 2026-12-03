package app.privatediary.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.privatediary.R
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * BiometricPrompt with a `CryptoObject` (SPEC 6.3): the fingerprint really unlocks the Keystore key.
 *
 * Only BIOMETRIC_STRONG is allowed, never DEVICE_CREDENTIAL (your requirement 1): otherwise anyone who knows the
 * phone's PIN could open the diary. The negative button is "Dùng mật khẩu".
 */
object BiometricUnlock {

    sealed interface Outcome {
        class Success(val cipher: Cipher) : Outcome

        /** "Dùng mật khẩu", back, or cancelled: fall back to the password without an error. */
        data object UsePassword : Outcome

        /** Too many attempts, sensor error...: show [message], fall back to the password. */
        class Error(val message: CharSequence) : Outcome
    }

    fun isStrongAvailable(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun promptInfo(context: Context): BiometricPrompt.PromptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(context.getString(R.string.bio_prompt_title))
        .setAllowedAuthenticators(BIOMETRIC_STRONG)
        .setNegativeButtonText(context.getString(R.string.bio_use_password))
        .setConfirmationRequired(false)
        .build()

    suspend fun authenticate(activity: FragmentActivity, cipher: Cipher): Outcome =
        suspendCancellableCoroutine { cont ->
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authorized = result.cryptoObject?.cipher
                    if (cont.isActive) {
                        cont.resume(if (authorized != null) Outcome.Success(authorized) else Outcome.UsePassword)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!cont.isActive) return
                    val userChoice = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    cont.resume(if (userChoice) Outcome.UsePassword else Outcome.Error(errString))
                }
                // onAuthenticationFailed (finger not recognised): the prompt stays open and lets the user retry.
            }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            prompt.authenticate(promptInfo(activity), BiometricPrompt.CryptoObject(cipher))
            cont.invokeOnCancellation { prompt.cancelAuthentication() }
        }
}
