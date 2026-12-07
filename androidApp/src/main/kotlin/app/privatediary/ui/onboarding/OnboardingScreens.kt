package app.privatediary.ui.onboarding

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import app.privatediary.ui.components.clearSecret
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.privatediary.R
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.PasswordPolicy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.newPasswordForm
import app.privatediary.ui.components.RecoveryKeyField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.PasswordField

private const val MS_PER_SECOND = 1000L

/** SPEC 4.1 step 1. */
@Composable
fun IntroScreen(onContinue: () -> Unit, onRestore: () -> Unit) {
    Screen(stringResource(R.string.intro_title)) {
        Text(stringResource(R.string.intro_body))
        Text(stringResource(R.string.intro_warning), color = MaterialTheme.colorScheme.error)
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().testTag(UiTags.INTRO_CONTINUE)) {
            Text(stringResource(R.string.action_continue))
        }
        // SPEC 7.5 step 6, decision E: a new password and recovery key first, then the restore into the empty diary.
        Text(stringResource(R.string.intro_restore_hint))
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth().testTag(UiTags.INTRO_RESTORE)) {
            Text(stringResource(R.string.intro_restore))
        }
    }
}

/** SPEC 4.1 step 2. The typed text is turned into a [Password] at once and the fields are cleared (SPEC 6.6). */
@Composable
fun CreatePasswordScreen(vm: OnboardingViewModel, policy: PasswordPolicy, onReady: () -> Unit) {
    val password = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    Screen(stringResource(R.string.create_password_title)) {
        val valid = newPasswordForm(password, repeat, policy, enabled = !vm.busy)
        vm.errorCode?.let { ErrorText(stringResource(R.string.create_keys_failed, it), UiTags.ONBOARDING_ERROR) }
        if (vm.busy) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.creating_keys))
            }
        }
        Button(
            onClick = {
                val secret = Password.fromChars(password.text)
                password.clearSecret()
                repeat.clearSecret()
                vm.createKeys(secret, onReady)
            },
            enabled = valid && !vm.busy,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.PASSWORD_SUBMIT),
        ) { Text(stringResource(R.string.action_continue)) }
    }
}

/**
 * SPEC 4.1 step 3: the 14 groups and the "write it down by hand" reminder. No copy, print or PDF action (your
 * requirement 4 and SPEC 4.1): a plain copy of the recovery key on this phone would let anyone holding it bypass the
 * password. FLAG_SECURE blocks screenshots; FLAG_KEEP_SCREEN_ON keeps the display on while the user writes.
 *
 * Review finding 7: when the screen turns off or the app goes to the background, the key is hidden (the groups are
 * no longer composed) and only the password just created shows it again. The same key is shown; none is created.
 */
@Composable
fun RecoveryKeyScreen(onboarding: OnboardingInteractor, vm: OnboardingViewModel, onContinue: () -> Unit) {
    BackHandler { /* No way back to the password: the key is already created. */ }
    val hidden by onboarding.keyHidden.collectAsState()
    // Background (and screen off, which stops the Activity): hide at once, not only after the lock timeout.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onboarding.hideKey() }
    Screen(stringResource(R.string.recovery_title)) {
        if (hidden) HiddenRecoveryKey(vm) else VisibleRecoveryKey(onboarding.recoveryGroups(), onContinue)
    }
}

@Composable
private fun ColumnScope.VisibleRecoveryKey(groups: List<String>, onContinue: () -> Unit) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    Text(
        stringResource(R.string.recovery_reminder),
        fontWeight = FontWeight.Bold,
        modifier = Modifier.testTag(UiTags.RECOVERY_REMINDER),
    )
    groups.chunked(2).forEachIndexed { row, pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            pair.forEachIndexed { col, group ->
                val index = row * 2 + col
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${index + 1}.", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        group,
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.testTag(UiTags.RECOVERY_GROUP_PREFIX + index),
                    )
                }
            }
        }
    }
    Text(stringResource(R.string.recovery_loss_warning), color = MaterialTheme.colorScheme.error)
    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().testTag(UiTags.RECOVERY_CONTINUE)) {
        Text(stringResource(R.string.recovery_written))
    }
}

@Composable
private fun HiddenRecoveryKey(vm: OnboardingViewModel) {
    val password = remember { TextFieldState() }
    val submit = {
        if (password.text.isNotEmpty() && !vm.busy) {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.reveal(secret)
        }
    }
    Text(stringResource(R.string.recovery_hidden), modifier = Modifier.testTag(UiTags.RECOVERY_HIDDEN))
    PasswordField(
        password,
        stringResource(R.string.password),
        UiTags.RECOVERY_REVEAL_PASSWORD,
        enabled = !vm.busy,
        onKeyboardAction = { submit() },
    )
    if (vm.wrong) ErrorText(stringResource(R.string.lock_wrong_password), UiTags.LOCK_ERROR)
    if (vm.lockoutMs > 0) {
        ErrorText(
            stringResource(R.string.change_locked_out, (vm.lockoutMs + MS_PER_SECOND - 1) / MS_PER_SECOND),
            UiTags.LOCKOUT,
        )
    }
    if (vm.busy) CircularProgressIndicator()
    Button(
        onClick = submit,
        enabled = !vm.busy && password.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.RECOVERY_REVEAL),
    ) { Text(stringResource(R.string.recovery_show_again)) }
}

/** SPEC 4.1 step 4: re-type 2 groups chosen at random. Nothing is written to disk before this succeeds. */
@Composable
fun ConfirmRecoveryScreen(
    vm: OnboardingViewModel,
    indices: Pair<Int, Int>,
    onBack: () -> Unit,
    onConfirmed: () -> Unit,
) {
    val first = remember { TextFieldState() }
    val second = remember { TextFieldState() }
    Screen(stringResource(R.string.confirm_title)) {
        Text(stringResource(R.string.confirm_body))
        RecoveryKeyField(
            first,
            stringResource(R.string.confirm_group, indices.first + 1),
            UiTags.CONFIRM_INPUT_PREFIX + indices.first,
            enabled = !vm.busy,
        )
        RecoveryKeyField(
            second,
            stringResource(R.string.confirm_group, indices.second + 1),
            UiTags.CONFIRM_INPUT_PREFIX + indices.second,
            enabled = !vm.busy,
        )
        if (vm.confirmFailed) ErrorText(stringResource(R.string.confirm_mismatch), UiTags.CONFIRM_ERROR)
        vm.errorCode?.let { ErrorText(stringResource(R.string.confirm_save_failed, it), UiTags.ONBOARDING_ERROR) }
        Button(
            onClick = {
                val a = first.text.toString()
                val b = second.text.toString()
                first.clearSecret()
                second.clearSecret()
                vm.confirm(a, b, onConfirmed)
            },
            enabled = !vm.busy && first.text.isNotEmpty() && second.text.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag(UiTags.CONFIRM_SUBMIT),
        ) { Text(stringResource(R.string.action_confirm)) }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.confirm_show_again))
        }
    }
}
