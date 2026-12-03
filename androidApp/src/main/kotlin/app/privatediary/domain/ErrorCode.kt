package app.privatediary.domain

import app.privatediary.security.BiometricKeyException
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException

/**
 * A short code for an unexpected failure, shown to the user so a problem can be described (review finding 1).
 * Never the exception message (which could carry data), only the failure kind: app classes are named explicitly
 * because R8 renames them in release; platform classes (KeyStoreException, ProviderException...) keep their names.
 */
fun errorCodeOf(t: Throwable): String = when (t) {
    is BiometricKeyException.KeyInvalidated -> "KS-INVALIDATED"
    is BiometricKeyException.KeyMissing -> "KS-MISSING"
    is BiometricKeyException.NotAuthenticated -> "KS-NOT-AUTHENTICATED"
    is BiometricKeyException.AuthenticationFailed -> "KS-TAG"
    is BiometricKeyException.Failed -> "KS-FAILED" + (t.cause?.let { "/" + it.javaClass.simpleName } ?: "")
    is CryptoException -> "KEYFILE"
    is IOException -> "IO/" + t.javaClass.simpleName
    else -> t.javaClass.simpleName.ifEmpty { "UNKNOWN" }
}
