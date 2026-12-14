package app.privatediary.desktop.ui.lock

import app.privatediary.desktop.outbox.DeviceNames
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.ui.ScreenModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** State of the "outbox missing / damaged / from a newer app" screen. */
data class OutboxProblemUiState(
    val problem: UnlockResult,
    val deviceName: String,
    val busy: Boolean = false,
    val message: LockMessage? = null,
) {
    /** A newer app's outbox is never replaced (SPEC 6.5): only "lock again" is offered. */
    val canCreate: Boolean get() = problem != UnlockResult.OutboxFromNewerVersion
}

/**
 * Right password but no usable outbox (SPEC 6.5 table, "Có / Không"): the user may create an empty outbox (new
 * device identity) after typing the password again (counted), or lock again.
 */
class OutboxProblemViewModel(
    private val vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    problem: UnlockResult,
    defaultDeviceName: String,
    private val onResult: (UnlockResult) -> Unit,
    private val onLockAgain: () -> Unit,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(OutboxProblemUiState(problem, defaultDeviceName))
    val state: StateFlow<OutboxProblemUiState> = mutableState.asStateFlow()

    fun setDeviceName(name: String) = mutableState.update { it.copy(deviceName = name) }

    val deviceNameValid: Boolean get() = DeviceNames.normalize(state.value.deviceName) != null

    /** The screen calls this and then wipes its field at once. */
    fun createEmptyOutbox(password: CharSequence) {
        val s = state.value
        val ready = !s.busy && s.canCreate && deviceNameValid
        if (!ready || password.isEmpty()) return
        val typed = password.toString()
        mutableState.update { it.copy(busy = true, message = null) }
        background({ guardedUnlock { vault.createEmptyOutbox(typed, s.deviceName) } }) { result ->
            val message = when (result) {
                null -> LockMessage.Failed
                UnlockResult.WrongPassword -> LockMessage.WrongPassword
                is UnlockResult.LockedOut -> LockMessage.LockedOut(0)
                UnlockResult.Cancelled -> LockMessage.Cancelled
                UnlockResult.CounterBusy -> LockMessage.FileBusy
                else -> null
            }
            mutableState.update { it.copy(busy = false, message = message) }
            if (message == null && result != null) onResult(result)
        }
    }

    fun lockAgain() = onLockAgain()
}
