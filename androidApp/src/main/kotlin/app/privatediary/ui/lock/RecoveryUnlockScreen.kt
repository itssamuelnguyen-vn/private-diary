package app.privatediary.ui.lock

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import app.privatediary.ui.components.clearSecret
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.newPasswordForm
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.Screen
import java.io.IOException
import kotlinx.coroutines.launch

enum class RecoveryMessage { Typo, WrongKey, Failed, Interrupted }

class RecoveryUnlockViewModel(private val unlock: UnlockInteractor) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<RecoveryMessage?>(null)
        private set

    /**
     * SPEC 6.3: recovery key → DEK → new password at once. A typo is reported before any key derivation
     * (`RecoveryKey.parse`). Takes ownership of [newPassword]; both secrets are wiped after use.
     */
    fun submit(typedKey: String, newPassword: Password) {
        val key = try {
            RecoveryKey.parse(typedKey)
        } catch (expectedTypo: CryptoException.RecoveryKeyTypo) {
            newPassword.close()
            message = RecoveryMessage.Typo
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                val result = key.use { k -> newPassword.use { p -> unlock.unlockWithRecoveryKey(k, p) } }
                message = when (result) {
                    UnlockInteractor.RecoveryResult.WrongKey -> RecoveryMessage.WrongKey
                    UnlockInteractor.RecoveryResult.Interrupted -> RecoveryMessage.Interrupted
                    UnlockInteractor.RecoveryResult.Success -> null
                }
            } catch (expectedWriteFailure: CryptoException) {
                message = RecoveryMessage.Failed
            } catch (expectedWriteFailure: IOException) {
                message = RecoveryMessage.Failed
            } finally {
                busy = false
            }
        }
    }
}

/** SPEC 4.2 "use recovery key" + SPEC 6.3: a new password must be set in the same step. */
@Composable
fun RecoveryUnlockScreen(vm: RecoveryUnlockViewModel, policy: PasswordPolicy, onBack: () -> Unit) {
    val key = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    Screen(stringResource(R.string.recovery_unlock_title), onBack = onBack) {
        Text(stringResource(R.string.recovery_unlock_body))
        RecoveryKeyField(key, stringResource(R.string.recovery_key), UiTags.RECOVERY_INPUT, enabled = !vm.busy)
        when (vm.message) {
            RecoveryMessage.Typo -> ErrorText(stringResource(R.string.recovery_typo), UiTags.RECOVERY_ERROR)
            RecoveryMessage.WrongKey -> ErrorText(stringResource(R.string.recovery_wrong), UiTags.RECOVERY_ERROR)
            RecoveryMessage.Failed -> ErrorText(stringResource(R.string.recovery_failed), UiTags.RECOVERY_ERROR)
            RecoveryMessage.Interrupted ->
                ErrorText(stringResource(R.string.recovery_interrupted), UiTags.RECOVERY_ERROR)
            null -> Unit
        }
        Text(stringResource(R.string.recovery_new_password), style = MaterialTheme.typography.titleMedium)
        val valid = newPasswordForm(password, repeat, policy, enabled = !vm.busy)
        if (vm.busy) CircularProgressIndicator()
        Button(
            onClick = {
                val typed = key.text.toString()
                val secret = Password.fromChars(password.text)
                key.clearSecret()
                password.clearSecret()
                repeat.clearSecret()
                vm.submit(typed, secret)
            },
            enabled = valid && key.text.isNotEmpty() && !vm.busy,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.RECOVERY_SUBMIT),
        ) { Text(stringResource(R.string.lock_unlock)) }
    }
}
