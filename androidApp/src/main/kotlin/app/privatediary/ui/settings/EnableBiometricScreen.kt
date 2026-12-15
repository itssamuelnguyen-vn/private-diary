package app.privatediary.ui.settings

import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.onboarding.OnboardingSteps
import app.privatediary.ui.onboarding.onboardingStep
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.BioEnableResult
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.PasswordField
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.clearSecret
import app.privatediary.ui.components.enableBiometric
import java.io.IOException
import kotlinx.coroutines.launch

private const val MS_PER_SECOND = 1000L

/** Checks the current password (counted, SPEC 4.2) before a fingerprint slot may be added (review finding 2). */
class ReauthViewModel(private val unlock: UnlockInteractor) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var wrong by mutableStateOf(false)
        private set
    var unreadable by mutableStateOf(false)
        private set
    var lockoutMs by mutableLongStateOf(0L)
        private set

    /** Takes ownership of [password] and wipes it after Argon2id. */
    fun verify(password: Password, onVerified: (Reauthenticated) -> Unit) {
        busy = true
        viewModelScope.launch {
            try {
                val r = password.use { unlock.reauthenticate(it) }
                wrong = r is UnlockInteractor.PasswordResult.Wrong
                when (r) {
                    is UnlockInteractor.PasswordResult.Verified -> onVerified(r.proof)
                    is UnlockInteractor.PasswordResult.Wrong -> lockoutMs = r.lockoutMs
                    is UnlockInteractor.PasswordResult.LockedOut -> lockoutMs = r.remainingMs
                    else -> Unit
                }
                unreadable = false
            } catch (expectedUnreadable: CryptoException) {
                unreadable = true
            } catch (expectedUnreadable: IOException) {
                unreadable = true
            } finally {
                busy = false
            }
        }
    }
}

/**
 * Enabling the fingerprint (SPEC 6.3, 4.15). Without [initialProof] the current password must be typed first
 * (review finding 2: an open session plus a finger enrolled in Android Settings is not enough to add a credential
 * that opens the diary for good). Onboarding step 5 passes the one-time proof from the confirmation step instead,
 * and offers "later" ([onboarding]).
 */
@Composable
fun EnableBiometricScreen(
    vm: ReauthViewModel,
    bio: BiometricInteractor,
    initialProof: Reauthenticated?,
    onboarding: Boolean,
    onDone: () -> Unit,
) {
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    var proof by remember { mutableStateOf(initialProof?.takeIf { it.isUnused }) }
    var enabling by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val genericError = stringResource(R.string.bio_enable_failed)

    val enable: (Reauthenticated) -> Unit = { p ->
        enabling = true
        error = null
        scope.launch {
            val r = enableBiometric(activity, bio, p)
            if (r is BioEnableResult.Failed) error = r.describe(genericError)
            if (!p.isUnused) proof = null
            enabling = false
            if (r == BioEnableResult.Enabled) onDone()
        }
    }
    if (onboarding) BackHandler(onBack = onDone)

    Screen(
        stringResource(if (onboarding) R.string.bio_title else R.string.bio_reauth_title),
        onBack = if (onboarding) null else onDone,
        step = if (onboarding) onboardingStep(OnboardingSteps.BIOMETRIC) else null,
    ) {
        Icon(
            DiaryIcons.Fingerprint,
            contentDescription = null,
            tint = Diary.colors.accent,
            modifier = Modifier.size(48.dp),
        )
        val busy = enabling || vm.busy
        val current = proof
        if (current == null) {
            PasswordStep(vm, busy) { secret ->
                vm.verify(secret) { p ->
                    proof = p
                    enable(p)
                }
            }
        } else {
            Text(stringResource(R.string.bio_body))
            Button(
                onClick = { enable(current) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.BIO_ENABLE),
            ) { Text(stringResource(R.string.bio_enable)) }
        }
        error?.let { ErrorText(it, UiTags.BIO_ERROR) }
        if (busy) CircularProgressIndicator()
        if (onboarding) {
            OutlinedButton(
                onClick = onDone,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.BIO_SKIP),
            ) { Text(stringResource(R.string.bio_later)) }
        }
    }
}

private fun BioEnableResult.Failed.describe(generic: String): String =
    message?.toString() ?: listOfNotNull(generic, code?.let { "($it)" }).joinToString(" ")

/** The current password; the typed text becomes a [Password] at once and the field is cleared (SPEC 6.6). */
@Composable
private fun PasswordStep(vm: ReauthViewModel, busy: Boolean, onSubmit: (Password) -> Unit) {
    val password = remember { TextFieldState() }
    Text(stringResource(R.string.bio_reauth_body))
    PasswordField(password, stringResource(R.string.change_old), UiTags.BIO_REAUTH_PASSWORD, enabled = !busy)
    if (vm.wrong) ErrorText(stringResource(R.string.lock_wrong_password), UiTags.BIO_ERROR)
    if (vm.unreadable) ErrorText(stringResource(R.string.lock_keyfile_unreadable), UiTags.BIO_ERROR)
    if (vm.lockoutMs > 0) {
        ErrorText(
            stringResource(R.string.change_locked_out, (vm.lockoutMs + MS_PER_SECOND - 1) / MS_PER_SECOND),
            UiTags.LOCKOUT,
        )
    }
    Button(
        onClick = {
            val secret = Password.fromChars(password.text)
            password.clearSecret()
            onSubmit(secret)
        },
        enabled = !busy && password.text.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.BIO_REAUTH_SUBMIT),
    ) { Text(stringResource(R.string.bio_reauth_submit)) }
}
