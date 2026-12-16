package app.privatediary.ui.lock

import androidx.compose.foundation.layout.ColumnScope
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.components.LOCK_WIDTH
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import app.privatediary.ui.components.clearSecret
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import app.privatediary.R
import app.privatediary.security.BiometricUnlock
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.Screen
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

private const val MS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60L

/**
 * SPEC 4.2: password, fingerprint, or "use recovery key". Shows no information about the diary. The fingerprint
 * prompt opens once by itself when the screen appears.
 */
@Composable
fun LockScreen(vm: LockViewModel, onUseRecoveryKey: () -> Unit) {
    val password = remember { TextFieldState() }
    val lockedOut = vm.lockoutRemainingMs > 0
    val startBio = rememberBiometricUnlock(vm)
    val submit = {
        if (password.text.isNotEmpty() && !vm.busy && !lockedOut) {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            vm.submit(secret)
        }
    }

    Screen(stringResource(R.string.app_name), tag = UiTags.LOCK_SCREEN, hero = true, maxWidth = LOCK_WIDTH) {
        Text(
            stringResource(R.string.lock_subtitle),
            color = Diary.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(
            password,
            stringResource(R.string.password),
            UiTags.LOCK_PASSWORD,
            enabled = !vm.busy && !lockedOut,
            onKeyboardAction = { submit() },
        )
        vm.message?.let { LockMessageText(it) }
        if (lockedOut) LockoutText(vm.lockoutRemainingMs)
        if (vm.busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        Button(
            onClick = submit,
            enabled = !vm.busy && !lockedOut,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(UiTags.LOCK_SUBMIT),
        ) { Text(stringResource(R.string.lock_unlock)) }
        OtherWays(vm, startBio, onUseRecoveryKey)
        Text(
            stringResource(R.string.lock_footer),
            style = MaterialTheme.typography.bodySmall,
            color = Diary.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Fingerprint, recovery key, and turning a broken fingerprint off (review finding 1). */
@Composable
private fun ColumnScope.OtherWays(vm: LockViewModel, startBio: (() -> Unit)?, onUseRecoveryKey: () -> Unit) {
        if (startBio != null) {
            OutlinedButton(
                onClick = startBio,
                enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(UiTags.LOCK_USE_BIO),
            ) {
                Icon(DiaryIcons.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.lock_use_bio), modifier = Modifier.padding(start = 8.dp))
            }
        }
        TextButton(
            onClick = onUseRecoveryKey,
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag(UiTags.LOCK_USE_RECOVERY),
        ) { Text(stringResource(R.string.lock_use_recovery)) }
        if (vm.canDisableBio) {
            // Review finding 1: a broken fingerprint key can always be removed here, before unlocking.
            TextButton(
                onClick = vm::disableBio,
                enabled = !vm.busy,
                modifier = Modifier.align(Alignment.CenterHorizontally).testTag(UiTags.LOCK_DISABLE_BIO),
            ) { Text(stringResource(R.string.lock_bio_disable)) }
        }
}

/**
 * Returns the action that runs BiometricPrompt (BIOMETRIC_STRONG only, DECRYPT cipher), or null when the fingerprint
 * is not enabled, failed earlier in this process, or the phone has no strong biometric. Starts the prompt once by
 * itself.
 *
 * Review finding 1: this coroutine is the boundary. [LockViewModel.runBiometric] catches every failure itself; the
 * exception handler is a second net, so nothing thrown here can ever crash the app.
 */
@Composable
private fun rememberBiometricUnlock(vm: LockViewModel): (() -> Unit)? {
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    var autoStarted by remember { mutableStateOf(false) }
    val available = vm.bioUsable && BiometricUnlock.isStrongAvailable(activity)
    val boundary = remember(vm) { CoroutineExceptionHandler { _, e -> vm.onBiometricCrash(e) } }
    val start: () -> Unit = {
        scope.launch {
            // A child of supervisorScope hands an uncaught exception to its own handler instead of the parent.
            supervisorScope {
                launch(boundary) { vm.runBiometric { BiometricUnlock.authenticate(activity, it) } }
            }
        }
    }
    LaunchedEffect(available) {
        if (available && !autoStarted) {
            autoStarted = true
            start()
        }
    }
    return start.takeIf { available }
}

@Composable
private fun LockMessageText(message: LockMessage) {
    val text = when (message) {
        LockMessage.WrongPassword -> stringResource(R.string.lock_wrong_password)
        LockMessage.KeyfileUnreadable -> stringResource(R.string.lock_keyfile_unreadable)
        LockMessage.BioInvalidated -> stringResource(R.string.lock_bio_invalidated)
        LockMessage.BioDisabled -> stringResource(R.string.lock_bio_disabled)
        is LockMessage.BioFailed -> stringResource(R.string.lock_bio_failed, message.code)
        is LockMessage.WipeRefused -> stringResource(R.string.lock_wipe_refused, message.code)
    }
    ErrorText(text, UiTags.LOCK_ERROR)
}

@Composable
private fun LockoutText(remainingMs: Long) {
    val seconds = (remainingMs + MS_PER_SECOND - 1) / MS_PER_SECOND
    ErrorText(
        stringResource(R.string.lock_lockout, seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE),
        UiTags.LOCKOUT,
    )
}
