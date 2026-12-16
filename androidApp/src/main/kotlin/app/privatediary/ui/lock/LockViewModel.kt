package app.privatediary.ui.lock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.errorCodeOf
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.MonotonicClock
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import java.io.IOException
import javax.crypto.Cipher
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LockMessage {
    data object WrongPassword : LockMessage

    data object KeyfileUnreadable : LockMessage

    data object BioInvalidated : LockMessage

    data object BioDisabled : LockMessage

    /** [code] names the failure kind only ([errorCodeOf]); no exception message, no data. */
    data class BioFailed(val code: String) : LockMessage

    /** "Delete all data" could not start; nothing was deleted. */
    data class WipeRefused(val code: String) : LockMessage
}

/**
 * Lock screen state (SPEC 4.2). Shows nothing about the diary; never keeps a password.
 *
 * Review finding 1: [runBiometric] is the coroutine boundary of the fingerprint flow. Nothing in it can crash the
 * app: any failure shows an error code, keeps the password field, and hides the fingerprint option for the rest of
 * the process. [disableBio] removes the fingerprint slot right here, without unlocking first.
 */
class LockViewModel(
    private val unlock: UnlockInteractor,
    private val bio: BiometricInteractor,
    private val clock: MonotonicClock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Everything is being deleted: this screen only shows until the app leaves it. */
    private val wiping: Boolean = false,
    takeRefusedWipe: () -> String? = { null },
) : ViewModel() {
    var busy by mutableStateOf(wiping)
        private set
    var message by mutableStateOf<LockMessage?>(takeRefusedWipe()?.let(LockMessage::WipeRefused))
        private set
    var lockoutRemainingMs by mutableLongStateOf(0L)
        private set

    /** The keyfile has a `bio` slot. */
    private var bioEnabled by mutableStateOf(false)
    private var bioFailed by mutableStateOf(bio.failedThisProcess)

    /** Show the fingerprint button and start the prompt by itself. */
    val bioUsable: Boolean get() = bioEnabled && !bioFailed && !wiping

    /** Show "turn off fingerprint unlock". */
    val canDisableBio: Boolean get() = bioEnabled

    private var countdown: Job? = null

    init {
        viewModelScope.launch {
            bioEnabled = withContext(io) { bio.isEnabled() }
            try {
                startCountdown(unlock.remainingLockoutMs())
            } catch (expectedUnreadable: IOException) {
                message = LockMessage.KeyfileUnreadable
            }
        }
    }

    /** Takes ownership of [password] and wipes it after Argon2id. */
    fun submit(password: Password) {
        busy = true
        viewModelScope.launch {
            var wiping = false
            try {
                when (val r = password.use { runUnlock(it) }) {
                    // The app leaves this screen; until then nothing more can be typed.
                    UnlockInteractor.PasswordResult.Wiping -> wiping = true
                    is UnlockInteractor.PasswordResult.Wrong -> {
                        message = LockMessage.WrongPassword
                        startCountdown(r.lockoutMs)
                    }
                    is UnlockInteractor.PasswordResult.LockedOut -> startCountdown(r.remainingMs)
                    // Interrupted: locked again during Argon2id; stay here, nothing to show.
                    else -> Unit
                }
            } finally {
                busy = wiping
            }
        }
    }

    private suspend fun runUnlock(password: Password): UnlockInteractor.PasswordResult? = try {
        unlock.unlockWithPassword(password)
    } catch (expectedUnreadable: CryptoException) {
        // Reported to the user; a wrong password is not an exception here (it is PasswordResult.Wrong).
        message = LockMessage.KeyfileUnreadable
        null
    } catch (expectedUnreadable: IOException) {
        message = LockMessage.KeyfileUnreadable
        null
    }

    /**
     * The whole fingerprint unlock: prepare the DECRYPT cipher, [authenticate] (BiometricPrompt, supplied by the
     * screen because it needs the Activity), unwrap and open. Never throws, except cancellation.
     */
    suspend fun runBiometric(authenticate: suspend (Cipher) -> BiometricUnlock.Outcome) {
        try {
            when (val prepared = withContext(io) { bio.prepareUnlock() }) {
                is BiometricInteractor.Prepared.Ready -> authenticateAndFinish(prepared, authenticate)
                BiometricInteractor.Prepared.NotEnabled -> bioEnabled = false
                BiometricInteractor.Prepared.Invalidated -> onInvalidated()
                is BiometricInteractor.Prepared.Failed -> onBioFailed(prepared.code)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // finding 1: never crash the lock screen
            onBiometricCrash(e)
        }
    }

    private suspend fun authenticateAndFinish(
        ready: BiometricInteractor.Prepared.Ready,
        authenticate: suspend (Cipher) -> BiometricUnlock.Outcome,
    ) {
        when (val outcome = authenticate(ready.cipher)) {
            is BiometricUnlock.Outcome.Success -> finish(ready, outcome.cipher)
            BiometricUnlock.Outcome.UsePassword -> Unit
            // Prompt errors (sensor locked out, hardware busy...) are temporary: message only.
            is BiometricUnlock.Outcome.Error -> message = LockMessage.BioFailed("PROMPT")
        }
    }

    private suspend fun finish(ready: BiometricInteractor.Prepared.Ready, cipher: Cipher) {
        busy = true
        try {
            when (val r = withContext(io) { bio.finishUnlock(ready, cipher) }) {
                BiometricInteractor.Finished.Unlocked, BiometricInteractor.Finished.Interrupted -> Unit
                BiometricInteractor.Finished.Invalidated -> onInvalidated()
                is BiometricInteractor.Finished.Failed -> onBioFailed(r.code)
            }
        } finally {
            busy = false
        }
    }

    /** For the screen scope's exception handler: whatever escaped is reported, not thrown. */
    fun onBiometricCrash(e: Throwable) {
        onBioFailed(errorCodeOf(e))
    }

    /** Removes the fingerprint slot; works while locked (it only takes a credential away). */
    fun disableBio() {
        busy = true
        viewModelScope.launch {
            try {
                val error = withContext(io) { bio.disable() }
                bioEnabled = withContext(io) { bio.isEnabled() }
                message = if (error == null) LockMessage.BioDisabled else LockMessage.BioFailed(error)
            } finally {
                busy = false
            }
        }
    }

    private fun onInvalidated() {
        bioEnabled = false
        message = LockMessage.BioInvalidated
    }

    private fun onBioFailed(code: String) {
        bio.markFailed()
        bioFailed = true
        message = LockMessage.BioFailed(code)
    }

    /** Counts down on the monotonic clock (SPEC 4.2): changing the system time does not shorten it. */
    private fun startCountdown(remainingMs: Long) {
        countdown?.cancel()
        if (remainingMs <= 0) {
            lockoutRemainingMs = 0
            return
        }
        val endsAt = clock.elapsedRealtimeMs() + remainingMs
        countdown = viewModelScope.launch {
            while (true) {
                lockoutRemainingMs = (endsAt - clock.elapsedRealtimeMs()).coerceAtLeast(0)
                if (lockoutRemainingMs == 0L) break
                delay(TICK_MS)
            }
        }
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
