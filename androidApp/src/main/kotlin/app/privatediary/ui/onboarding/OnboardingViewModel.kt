package app.privatediary.ui.onboarding

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.errorCodeOf
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds only UI flags. Keys stay in [OnboardingInteractor]; passwords are never kept (SPEC 6.6). Expected failures
 * (Argon2id out of memory, keyfile not writable) become an error code on screen, not a crash (review finding 10).
 */
class OnboardingViewModel(private val onboarding: OnboardingInteractor) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var confirmFailed by mutableStateOf(false)
        private set
    var errorCode by mutableStateOf<String?>(null)
        private set

    /** Wrong password when showing the recovery key again (finding 7). */
    var wrong by mutableStateOf(false)
        private set
    var lockoutMs by mutableLongStateOf(0L)
        private set

    /** Takes ownership of [password] and closes (wipes) it after the KDF. */
    fun createKeys(password: Password, onReady: () -> Unit) {
        busy = true
        errorCode = null
        viewModelScope.launch {
            try {
                password.use { onboarding.prepare(it) }
                onReady()
            } catch (expected: CryptoException) {
                errorCode = errorCodeOf(expected)
            } finally {
                busy = false
            }
        }
    }

    fun confirm(first: String, second: String, onConfirmed: () -> Unit) {
        busy = true
        errorCode = null
        viewModelScope.launch {
            val ok = try {
                withContext(Dispatchers.IO) { onboarding.confirm(first, second) }
            } catch (expected: CryptoException) {
                errorCode = errorCodeOf(expected)
                null
            } finally {
                busy = false
            }
            confirmFailed = ok == false
            if (ok == true) onConfirmed()
        }
    }

    /** Shows the hidden recovery key again (finding 7). Takes ownership of [password]. */
    fun reveal(password: Password) {
        busy = true
        viewModelScope.launch {
            try {
                val r = password.use { onboarding.reveal(it) }
                wrong = r is UnlockInteractor.PasswordResult.Wrong
                lockoutMs = when (r) {
                    is UnlockInteractor.PasswordResult.Wrong -> r.lockoutMs
                    is UnlockInteractor.PasswordResult.LockedOut -> r.remainingMs
                    else -> 0
                }
            } catch (expected: IOException) {
                errorCode = errorCodeOf(expected)
            } finally {
                busy = false
            }
        }
    }
}
