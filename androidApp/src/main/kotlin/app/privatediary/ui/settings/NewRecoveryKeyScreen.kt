package app.privatediary.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.privatediary.R
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.onboarding.ConfirmGroups
import app.privatediary.ui.onboarding.HiddenRecoveryKey
import app.privatediary.ui.onboarding.VisibleRecoveryKey

/**
 * "New recovery key" (SPEC 4.15, 6.3): the password, the 14 groups, two of them typed back; then the offer to back up,
 * because the backups made before still open with the old key only.
 */
@Composable
fun NewRecoveryKeyScreen(vm: NewRecoveryKeyViewModel, onBackup: () -> Unit, onDone: () -> Unit) {
    val stage by vm.stage.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.hide() }
    Screen(stringResource(R.string.new_key_title), onBack = onDone) {
        val indices = vm.confirmationIndices
        when {
            vm.done -> NewKeyDone(onBackup, onDone)
            stage == NewRecoveryKey.Stage.HIDDEN -> {
                Text(stringResource(R.string.new_key_hidden), modifier = Modifier.testTag(UiTags.RECOVERY_HIDDEN))
                HiddenRecoveryKey(vm.busy, vm.wrong, vm.lockoutMs, vm::reveal)
            }
            stage == NewRecoveryKey.Stage.SHOWN && vm.confirming && indices != null ->
                ConfirmGroups(indices, vm.busy, vm.mismatch, vm.errorCode, { vm.confirming = false }, vm::confirm)
            stage == NewRecoveryKey.Stage.SHOWN -> VisibleRecoveryKey(vm.groups) { vm.confirming = true }
            // The key is being written: neither the question nor the password again.
            vm.confirming && vm.busy -> CircularProgressIndicator()
            else -> NewKeyStart(vm)
        }
    }
}

@Composable
private fun NewKeyStart(vm: NewRecoveryKeyViewModel) {
    val password = remember { TextFieldState() }
    val submit = {
        if (password.text.isNotEmpty() && !vm.busy) {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.create(secret)
        }
    }
    Text(stringResource(R.string.new_key_body))
    NoticeBox(stringResource(R.string.new_key_old_backups), NoticeKind.WARNING)
    PasswordField(
        password,
        stringResource(R.string.change_old),
        UiTags.CHECK_PASSWORD,
        enabled = !vm.busy,
        onKeyboardAction = { submit() },
    )
    PasswordCheckError(vm.wrong, unreadable = false, vm.lockoutMs)
    vm.errorCode?.let { ErrorText(stringResource(R.string.new_key_failed, it), UiTags.CHECK_ERROR) }
    if (vm.busy) CircularProgressIndicator()
    Button(
        onClick = submit,
        enabled = !vm.busy && password.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.CHECK_SUBMIT),
    ) { Text(stringResource(R.string.new_key_create)) }
}

@Composable
private fun ColumnScope.NewKeyDone(onBackup: () -> Unit, onDone: () -> Unit) {
    NoticeBox(stringResource(R.string.new_key_done), NoticeKind.NOTE, tag = UiTags.NEW_KEY_DONE)
    Text(stringResource(R.string.new_key_backup_hint))
    Button(onBackup, Modifier.fillMaxWidth().testTag(UiTags.NEW_KEY_BACKUP)) {
        Text(stringResource(R.string.new_key_backup_now))
    }
    OutlinedButton(onDone, Modifier.fillMaxWidth().testTag(UiTags.NEW_KEY_LATER)) {
        Text(stringResource(R.string.new_key_later))
    }
}
