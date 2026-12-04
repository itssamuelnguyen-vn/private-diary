package app.privatediary.desktop.ui.onboarding

import app.privatediary.desktop.outbox.DeviceNames
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.VaultException
import app.privatediary.desktop.security.WindowsAccountKeyException
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.desktop.ui.checkNewPassword
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Why setup did not finish (shown on the setup screen). */
sealed interface SetupError {
    data object WeakPassword : SetupError

    data object BadDeviceName : SetupError

    data class WindowsAccount(val errorCode: Int) : SetupError

    data object WriteFailed : SetupError
}

/** State of the setup screen; the password stays in the screen's fields (SPEC 6.6). */
data class SetupUiState(
    val deviceName: String,
    val rememberOnWindows: Boolean = false,
    val windowsAccountAvailable: Boolean,
    val busy: Boolean = false,
    val error: SetupError? = null,
)

/**
 * First-time setup on the desktop (SPEC 5.1): a desktop password (≥ 10 characters, zxcvbn ≥ 3), the device name
 * (default: the computer name) and the "remember on this Windows account" option, OFF by default. There is no
 * recovery key: the screen says so before anything is created.
 */
class SetupViewModel(
    private val vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    defaultDeviceName: String,
    windowsAccountAvailable: Boolean,
    private val onDone: () -> Unit,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(
        SetupUiState(deviceName = defaultDeviceName, windowsAccountAvailable = windowsAccountAvailable),
    )
    val state: StateFlow<SetupUiState> = mutableState.asStateFlow()

    fun setDeviceName(name: String) = mutableState.update { it.copy(deviceName = name, error = null) }

    fun setRememberOnWindows(on: Boolean) = mutableState.update {
        it.copy(rememberOnWindows = on && it.windowsAccountAvailable)
    }

    val deviceNameValid: Boolean get() = DeviceNames.normalize(state.value.deviceName) != null

    /** The screen calls this and then wipes both fields at once. */
    fun create(password: CharSequence, confirm: CharSequence) {
        val s = state.value
        val refused = when {
            !deviceNameValid -> SetupError.BadDeviceName
            !checkNewPassword(password, confirm, listOf(s.deviceName)).acceptable -> SetupError.WeakPassword
            else -> null
        }
        if (s.busy || refused != null) {
            mutableState.update { it.copy(error = refused ?: it.error) }
            return
        }
        val typed = password.toString()
        mutableState.update { it.copy(busy = true, error = null) }
        background({ runSetup(typed, s) }) { error ->
            mutableState.update { it.copy(busy = false, error = error) }
            if (error == null) onDone()
        }
    }

    private fun runSetup(password: String, s: SetupUiState): SetupError? = try {
        vault.setup(password, s.deviceName, s.rememberOnWindows)
        null
    } catch (expected: VaultException.PasswordTooShort) {
        SetupError.WeakPassword
    } catch (expected: VaultException.PasswordTooWeak) {
        SetupError.WeakPassword
    } catch (expected: OutboxException.InvalidDeviceName) {
        SetupError.BadDeviceName
    } catch (e: WindowsAccountKeyException) {
        SetupError.WindowsAccount(e.errorCode)
    } catch (expected: CryptoException.KeyfileWriteFailed) {
        SetupError.WriteFailed
    } catch (expected: IOException) {
        SetupError.WriteFailed
    }
}
