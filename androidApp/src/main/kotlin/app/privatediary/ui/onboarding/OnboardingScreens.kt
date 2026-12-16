package app.privatediary.ui.onboarding

import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.NoticeBox
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.BorderStroke
import android.view.Window
import android.view.WindowManager
import java.util.WeakHashMap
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
import app.privatediary.ui.settings.RecoveryKeyReaders

private const val MS_PER_SECOND = 1000L

/** SPEC 4.1's five steps, as numbered on screen. */
internal object OnboardingSteps {
    const val INTRO = 1
    const val PASSWORD = 2
    const val KEY = 3
    const val CONFIRM = 4
    const val BIOMETRIC = 5
    const val COUNT = 5
}

/** "Bước 2/5": where the user is in SPEC 4.1's five steps. */
@Composable
internal fun onboardingStep(step: Int): String = stringResource(R.string.onboarding_step, step, OnboardingSteps.COUNT)

/** SPEC 4.1 step 1. */
@Composable
fun IntroScreen(onContinue: () -> Unit, onRestore: () -> Unit) {
    Screen(stringResource(R.string.intro_title), hero = true, step = onboardingStep(OnboardingSteps.INTRO)) {
        Text(stringResource(R.string.intro_body), style = MaterialTheme.typography.bodyLarge)
        NoticeBox(stringResource(R.string.intro_warning), NoticeKind.WARNING)
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().testTag(UiTags.INTRO_CONTINUE)) {
            Text(stringResource(R.string.action_continue))
        }
        // SPEC 7.5 step 6, decision E: a new password and recovery key first, then the restore into the empty diary.
        Text(stringResource(R.string.intro_restore_hint), color = Diary.colors.muted)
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
    Screen(stringResource(R.string.create_password_title), step = onboardingStep(OnboardingSteps.PASSWORD)) {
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
    Screen(stringResource(R.string.recovery_title), step = onboardingStep(OnboardingSteps.KEY)) {
        if (hidden) {
            Text(stringResource(R.string.recovery_hidden), modifier = Modifier.testTag(UiTags.RECOVERY_HIDDEN))
            HiddenRecoveryKey(vm.busy, vm.wrong, vm.lockoutMs, vm::reveal)
        } else {
            VisibleRecoveryKey(onboarding.recoveryGroups(), onContinue)
        }
    }
}

/** How many places of a window want the screen on. Main thread only. */
private val keepingScreenOn = WeakHashMap<Window, Int>()

/**
 * While the key is copied and typed back: a lock in between drops a new recovery key. Counted, because two screens are
 * there at once while one replaces the other, and the old one goes last (review phase-3e-1 #16).
 */
@Composable
internal fun KeepScreenOn() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        keepingScreenOn[window] = (keepingScreenOn[window] ?: 0) + 1
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            val left = (keepingScreenOn[window] ?: 1) - 1
            keepingScreenOn[window] = left
            if (left == 0) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** The 14 groups; also for a new recovery key (SPEC 6.3). */
@Composable
internal fun ColumnScope.VisibleRecoveryKey(groups: List<String>, onContinue: () -> Unit) {
    KeepScreenOn()
    RecoveryKeyReaders()
    NoticeBox(stringResource(R.string.recovery_reminder), NoticeKind.NOTE, tag = UiTags.RECOVERY_REMINDER)
    Surface(
        color = Diary.colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, Diary.colors.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            groups.chunked(2).forEachIndexed { row, pair ->
                Row(Modifier.fillMaxWidth()) {
                    pair.forEachIndexed { col, group -> KeyGroup(row * 2 + col, group, Modifier.weight(1f)) }
                }
            }
        }
    }
    NoticeBox(stringResource(R.string.recovery_loss_warning), NoticeKind.WARNING)
    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().testTag(UiTags.RECOVERY_CONTINUE)) {
        Text(stringResource(R.string.recovery_written))
    }
}

/** One of the 14 groups: its number right-aligned in a fixed column (no shift at 10–14), then the group. */
@Composable
private fun KeyGroup(index: Int, group: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.recovery_group_number, index + 1),
            style = MaterialTheme.typography.bodyMedium,
            color = Diary.colors.muted,
            textAlign = TextAlign.End,
            modifier = Modifier.width(32.dp),
        )
        Text(
            group,
            style = Diary.styles.keyGroup,
            modifier = Modifier.padding(start = 10.dp).testTag(UiTags.RECOVERY_GROUP_PREFIX + index),
        )
    }
}

/** The key is hidden; [onReveal] takes ownership of the password. Also for a new recovery key (SPEC 6.3). */
@Composable
internal fun HiddenRecoveryKey(busy: Boolean, wrong: Boolean, lockoutMs: Long, onReveal: (Password) -> Unit) {
    val password = remember { TextFieldState() }
    val submit = {
        if (password.text.isNotEmpty() && !busy) {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            onReveal(secret)
        }
    }
    Icon(DiaryIcons.Lock, contentDescription = null, tint = Diary.colors.muted, modifier = Modifier.size(32.dp))
    PasswordField(
        password,
        stringResource(R.string.password),
        UiTags.RECOVERY_REVEAL_PASSWORD,
        enabled = !busy,
        onKeyboardAction = { submit() },
    )
    if (wrong) ErrorText(stringResource(R.string.lock_wrong_password), UiTags.LOCK_ERROR)
    if (lockoutMs > 0) {
        ErrorText(
            stringResource(R.string.change_locked_out, (lockoutMs + MS_PER_SECOND - 1) / MS_PER_SECOND),
            UiTags.LOCKOUT,
        )
    }
    if (busy) CircularProgressIndicator()
    Button(
        onClick = submit,
        enabled = !busy && password.text.isNotEmpty(),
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
    Screen(stringResource(R.string.confirm_title), step = onboardingStep(OnboardingSteps.CONFIRM)) {
        ConfirmGroups(indices, vm.busy, vm.confirmFailed, vm.errorCode, onBack) { a, b ->
            vm.confirm(a, b, onConfirmed)
        }
    }
}

/** Two groups typed back, and the way back to the key. Also for a new recovery key (SPEC 6.3). */
@Composable
internal fun ConfirmGroups(
    indices: Pair<Int, Int>,
    busy: Boolean,
    mismatch: Boolean,
    errorCode: String?,
    onBack: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    val first = remember { TextFieldState() }
    val second = remember { TextFieldState() }
    KeepScreenOn()
    Text(stringResource(R.string.confirm_body))
    RecoveryKeyField(
        first,
        stringResource(R.string.confirm_group, indices.first + 1),
        UiTags.CONFIRM_INPUT_PREFIX + indices.first,
        enabled = !busy,
    )
    RecoveryKeyField(
        second,
        stringResource(R.string.confirm_group, indices.second + 1),
        UiTags.CONFIRM_INPUT_PREFIX + indices.second,
        enabled = !busy,
    )
    if (mismatch) ErrorText(stringResource(R.string.confirm_mismatch), UiTags.CONFIRM_ERROR)
    errorCode?.let { ErrorText(stringResource(R.string.confirm_save_failed, it), UiTags.ONBOARDING_ERROR) }
    Button(
        onClick = {
            val a = first.text.toString()
            val b = second.text.toString()
            first.clearSecret()
            second.clearSecret()
            onConfirm(a, b)
        },
        enabled = !busy && first.text.isNotEmpty() && second.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.CONFIRM_SUBMIT),
    ) { Text(stringResource(R.string.action_confirm)) }
    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.confirm_show_again))
    }
}
