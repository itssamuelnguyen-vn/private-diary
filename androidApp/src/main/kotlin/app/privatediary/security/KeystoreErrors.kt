package app.privatediary.security

import android.os.Build
import android.security.KeyStoreException
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.UserNotAuthenticatedException
import java.security.ProviderException
import javax.crypto.IllegalBlockSizeException

/**
 * Generates with StrongBox first and falls back to a regular Keystore key. Returns true if StrongBox backs it.
 *
 * Review finding 5b: some devices report a StrongBox failure as a plain [ProviderException] instead of
 * `StrongBoxUnavailableException` (which is a subclass), so any ProviderException while StrongBox is requested
 * falls back. A failure of the regular key is not caught.
 */
internal fun generateWithStrongBoxFallback(generate: (strongBox: Boolean) -> Unit): Boolean = try {
    generate(true)
    true
} catch (ignored: ProviderException) {
    generate(false)
    false
}

/**
 * Maps a failed `Cipher.doFinal` of the Keystore key (review finding 6). Only a missing user authentication becomes
 * [BiometricKeyException.NotAuthenticated]; every other failure is [BiometricKeyException.Failed], so the UI drops
 * to the password instead of showing BiometricPrompt again and again.
 *
 * On API 29–32 the Keystore cause is a hidden class: those failures map to [BiometricKeyException.Failed] too
 * (the safe side: ask for the password).
 */
internal fun classifyDoFinalError(e: IllegalBlockSizeException): BiometricKeyException {
    val cause = e.cause
    return when {
        cause is KeyPermanentlyInvalidatedException -> BiometricKeyException.KeyInvalidated(e)
        cause is UserNotAuthenticatedException -> BiometricKeyException.NotAuthenticated(e)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cause is KeyStoreException &&
            cause.requiresUserAuthentication() -> BiometricKeyException.NotAuthenticated(e)
        else -> BiometricKeyException.Failed(e)
    }
}
