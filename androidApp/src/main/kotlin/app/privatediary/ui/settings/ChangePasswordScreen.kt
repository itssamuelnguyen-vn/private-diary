package app.privatediary.ui.settings

import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.NoticeBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import app.privatediary.ui.components.clearSecret
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.newPasswordForm
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.rememberSecretFieldState
import kotlinx.coroutines.launch

private const val MS_PER_SECOND = 1000L

class ChangePasswordViewModel(private val unlock: UnlockInteractor) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set
    var wrong by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var lockoutMs by mutableLongStateOf(0L)
        private set

    /** SPEC 6.3: the old password counts against the attempt limit like the lock screen (SPEC 4.2). */
    fun submit(old: Password, new: Password) {
        busy = true
        viewModelScope.launch {
            try {
                val result = old.use { o -> new.use { n -> unlock.changePassword(o, n) } }
                wrong = result is UnlockInteractor.PasswordResult.Wrong
                lockoutMs = when (result) {
                    is UnlockInteractor.PasswordResult.Wrong -> result.lockoutMs
                    is UnlockInteractor.PasswordResult.LockedOut -> result.remainingMs
                    else -> 0L
                }
                done = result == UnlockInteractor.PasswordResult.Success
            } catch (expectedWriteFailure: CryptoException) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
}

/** SPEC 6.3 "change password" (phase 1 "done when"): old password, new salt, DEK and database unchanged. */
@Composable
fun ChangePasswordScreen(vm: ChangePasswordViewModel, policy: PasswordPolicy, onDone: () -> Unit) {
    val old = rememberSecretFieldState()
    val password = rememberSecretFieldState()
    val repeat = rememberSecretFieldState()
    Screen(stringResource(R.string.change_title), onBack = onDone) {
        if (vm.done) {
            Text(
                stringResource(R.string.change_done),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(UiTags.CHANGE_DONE),
            )
            // SPEC 7.3: a new password does not re-encrypt older backups.
            NoticeBox(stringResource(R.string.change_old_backups), NoticeKind.NOTE, tag = UiTags.CHANGE_OLD_BACKUPS)
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_back)) }
        } else {
            ChangePasswordForm(vm, policy, old, password, repeat)
        }
    }
}

@Composable
private fun ChangePasswordForm(
    vm: ChangePasswordViewModel,
    policy: PasswordPolicy,
    old: TextFieldState,
    password: TextFieldState,
    repeat: TextFieldState,
) {
    PasswordField(
        old,
        stringResource(R.string.change_old),
        UiTags.CHANGE_OLD,
        enabled = !vm.busy,
        imeAction = ImeAction.Next,
    )
    if (vm.wrong) ErrorText(stringResource(R.string.lock_wrong_password), UiTags.CHANGE_ERROR)
    if (vm.failed) ErrorText(stringResource(R.string.change_failed), UiTags.CHANGE_ERROR)
    if (vm.lockoutMs > 0) {
        ErrorText(
            stringResource(R.string.change_locked_out, (vm.lockoutMs + MS_PER_SECOND - 1) / MS_PER_SECOND),
            UiTags.LOCKOUT,
        )
    }
    val valid = newPasswordForm(password, repeat, policy, enabled = !vm.busy)
    if (vm.busy) CircularProgressIndicator()
    Button(
        onClick = {
            val oldSecret = Password.fromChars(old.text)
            val newSecret = Password.fromChars(password.text)
            old.clearSecret()
            password.clearSecret()
            repeat.clearSecret()
            vm.submit(oldSecret, newSecret)
        },
        enabled = valid && old.text.isNotEmpty() && !vm.busy,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.CHANGE_SUBMIT),
    ) { Text(stringResource(R.string.change_submit)) }
}
