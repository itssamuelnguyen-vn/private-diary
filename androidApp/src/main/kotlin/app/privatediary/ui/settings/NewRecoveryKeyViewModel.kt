package app.privatediary.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.errorCodeOf
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import java.io.IOException
import kotlinx.coroutines.launch

/** Only flags: the new key stays in [NewRecoveryKey], which drops it on a lock; leaving the screen drops it too. */
class NewRecoveryKeyViewModel(private val newKey: NewRecoveryKey) : ViewModel() {
    val stage = newKey.stage

    var busy by mutableStateOf(false)
        private set
    var wrong by mutableStateOf(false)
        private set
    var lockoutMs by mutableLongStateOf(0L)
        private set
    var errorCode by mutableStateOf<String?>(null)
        private set

    /** The user has written it down and types two groups back. */
    var confirming by mutableStateOf(false)
    var mismatch by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set

    val groups: List<String> get() = newKey.groups()
    val confirmationIndices: Pair<Int, Int>? get() = newKey.confirmationIndices()

    /** Takes ownership of [password]. */
    fun create(password: Password) = check { password.use { newKey.prepare(it) } }

    /** Takes ownership of [password]. */
    fun reveal(password: Password) = check { password.use { newKey.reveal(it) } }

    /** The app goes to the background: the key is hidden, and a half-typed confirmation starts again. */
    fun hide() {
        newKey.hide()
        confirming = false
    }

    fun confirm(first: String, second: String) = run {
        when (newKey.confirm(first, second)) {
            NewRecoveryKey.Confirmed.DONE -> done = true
            NewRecoveryKey.Confirmed.MISMATCH -> mismatch = true
            NewRecoveryKey.Confirmed.GONE -> confirming = false
        }
    }

    private fun check(block: suspend () -> UnlockInteractor.PasswordResult) = run {
        val r = block()
        wrong = r is UnlockInteractor.PasswordResult.Wrong
        lockoutMs = when (r) {
            is UnlockInteractor.PasswordResult.Wrong -> r.lockoutMs
            is UnlockInteractor.PasswordResult.LockedOut -> r.remainingMs
            else -> 0
        }
    }

    private fun run(block: suspend () -> Unit) {
        busy = true
        errorCode = null
        mismatch = false
        viewModelScope.launch {
            try {
                block()
            } catch (expected: CryptoException) {
                errorCode = errorCodeOf(expected)
                confirming = false
            } catch (expected: IOException) {
                errorCode = errorCodeOf(expected)
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() = newKey.discard()
}
