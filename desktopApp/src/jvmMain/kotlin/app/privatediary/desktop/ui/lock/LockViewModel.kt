package app.privatediary.desktop.ui.lock

import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.desktop.ui.ScreenModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the lock screen says under the password field. */
sealed interface LockMessage {
    data object WrongPassword : LockMessage

    /** Locked out until [untilMs] on the monotonic clock (SPEC 4.2, 6.5). */
    data class LockedOut(val untilMs: Long) : LockMessage

    /** The Windows account could not open the app; the password still works. [errorCode] is Win32's. */
    data class WindowsAccountFailed(val errorCode: Int) : LockMessage

    /** A lock (sleep, Win+L) came while the key was being derived: try again. */
    data object Cancelled : LockMessage

    /** Another program holds the app's attempt counter file: close it and try again (still locked). */
    data object FileBusy : LockMessage

    /** Any other error ended the attempt (still locked). Carries no detail: no path, no exception type. */
    data object Failed : LockMessage
}

/** State of the lock screen. The password itself never lives here (SPEC 6.6): the screen keeps and wipes it. */
data class LockUiState(
    val busy: Boolean = false,
    val message: LockMessage? = null,
    val windowsAccountEnabled: Boolean = false,
    val lockReason: LockReason? = null,
)

/**
 * The lock screen (SPEC 4.2 adapted for the desktop, 5.1 step 4): password, or the explicit "open with the Windows
 * account" button when that option is on. Final results (unlocked, outbox or keyfile problems) go to [onResult].
 */
class LockViewModel(
    private val vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    private val clock: MonotonicClock,
    reason: LockReason?,
    private val onResult: (UnlockResult) -> Unit,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(LockUiState(lockReason = reason))
    val state: StateFlow<LockUiState> = mutableState.asStateFlow()

    init {
        background({ vault.windowsAccount.isEnabled() }) { enabled ->
            mutableState.update { it.copy(windowsAccountEnabled = enabled) }
        }
    }

    /** Remaining lockout in ms (0 when none), for the countdown. */
    fun remainingLockoutMs(): Long = (state.value.message as? LockMessage.LockedOut)
        ?.let { (it.untilMs - clock.nowMs()).coerceAtLeast(0) } ?: 0

    /** The screen calls this and then wipes its field at once. */
    fun unlock(password: CharSequence) {
        if (state.value.busy || password.isEmpty()) return
        val typed = password.toString()
        mutableState.update { it.copy(busy = true, message = null) }
        background({ guardedUnlock { vault.unlock(typed) } }, ::handle)
    }

    fun unlockWithWindowsAccount() {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        background({ guardedUnlock { vault.windowsAccount.unlock() } }, ::handle)
    }

    /** "Turn off" after a Windows account failure (removes the slot, no password needed). */
    fun disableWindowsAccount() {
        background({ vault.windowsAccount.disable() }) {
            mutableState.update { it.copy(windowsAccountEnabled = false, message = null) }
        }
    }

    private fun handle(result: UnlockResult?) {
        val message = when (result) {
            null -> LockMessage.Failed
            UnlockResult.CounterBusy -> LockMessage.FileBusy
            UnlockResult.WrongPassword -> LockMessage.WrongPassword
            is UnlockResult.LockedOut -> LockMessage.LockedOut(clock.nowMs() + result.remainingMs)
            is UnlockResult.WindowsAccountFailed -> LockMessage.WindowsAccountFailed(result.errorCode)
            UnlockResult.Cancelled -> LockMessage.Cancelled
            UnlockResult.WindowsAccountNotEnabled -> null
            else -> {
                mutableState.update { it.copy(busy = false) }
                onResult(result)
                return
            }
        }
        mutableState.update {
            it.copy(
                busy = false,
                message = message,
                windowsAccountEnabled = it.windowsAccountEnabled && result != UnlockResult.WindowsAccountNotEnabled,
            )
        }
    }
}

/**
 * The boundary of a screen that unlocks (CONVENTION 3.2): an error no one expected ends the attempt as null, shown as
 * [LockMessage.Failed], instead of leaving the screen busy for good. The vault never opens the session on an error,
 * so the app stays locked. [Error]s (out of memory) are not caught.
 */
internal inline fun guardedUnlock(work: () -> UnlockResult): UnlockResult? = try {
    work()
} catch (@Suppress("TooGenericExceptionCaught") ignoredUnexpected: Exception) { // boundary: LockMessage.Failed
    null
}
