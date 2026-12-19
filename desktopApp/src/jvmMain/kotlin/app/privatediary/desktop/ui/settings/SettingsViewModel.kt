package app.privatediary.desktop.ui.settings

import app.privatediary.desktop.ui.LanguagePreferenceStore
import app.privatediary.desktop.outbox.DeviceNames
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.DesktopVault.ChangeResult
import app.privatediary.desktop.security.SessionLockedException
import app.privatediary.desktop.security.VaultException
import app.privatediary.desktop.security.WindowsAccountKeyException
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.desktop.ui.theme.ThemeController
import app.privatediary.desktop.ui.theme.ThemeMode
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Result line of the settings dialog. */
sealed interface SettingsMessage {
    data object Saved : SettingsMessage

    data object WrongPassword : SettingsMessage

    /** Wrong too often (SPEC 4.2): locked until [untilMs] on the app's monotonic clock; the dialog counts down. */
    data class LockedOut(val untilMs: Long) : SettingsMessage

    data object WeakPassword : SettingsMessage

    data object BadDeviceName : SettingsMessage

    data class WindowsAccountFailed(val errorCode: Int) : SettingsMessage

    data object Failed : SettingsMessage

    /** Another program holds the attempt counter file: nothing was changed (as LockMessage.FileBusy). */
    data object FileBusy : SettingsMessage
}

/** Callbacks of the settings dialog. */
class SettingsActions(
    val onDeviceName: (String) -> Unit,
    val onSaveDeviceName: () -> Unit,
    val onPage: (SettingsPage) -> Unit,
    val onChangePassword: (CharSequence, CharSequence) -> Unit,
    val onEnableWindowsAccount: (CharSequence) -> Unit,
    val onDisableWindowsAccount: () -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onClose: () -> Unit,
    val onLanguage: (String) -> Unit = {},
    /** The lockout left, in ms (0 when none): the password pages count down and wait (review 7e-D L3). */
    val remainingLockoutMs: () -> Long = { 0L },
)

/** Which form of the settings dialog is shown. */
enum class SettingsPage { MAIN, CHANGE_PASSWORD, ENABLE_WINDOWS_ACCOUNT }

data class SettingsUiState(
    val open: Boolean = false,
    val page: SettingsPage = SettingsPage.MAIN,
    val deviceName: String = "",
    val windowsAccountAvailable: Boolean = false,
    val windowsAccountEnabled: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val busy: Boolean = false,
    val message: SettingsMessage? = null,
)

/**
 * Settings of the unlocked app: device name, change password (old one counted, SPEC 6.5), and "remember on this
 * Windows account" (SPEC 5.1 step 4): turning it on asks for the password (counted), turning it off does not.
 * Passwords stay in the dialog's fields (SPEC 6.6). The theme (docs/design/desktop-ui.md section 1) applies at once
 * and is stored in ui_settings.json.
 */
class SettingsViewModel(
    private val vault: DesktopVault,
    private val session: DesktopSession,
    private val theme: ThemeController,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    language: LanguagePreferenceStore? = null,
    private val clock: MonotonicClock = MonotonicClock.SYSTEM,
) : ScreenModel(scope, io) {
    /** The language choice (docs/design/android-ui.md, Ngôn ngữ D1). */
    val languageSetting: LanguageSetting = LanguageSetting(language, scope, io)

    private val mutableState = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()

    fun open() {
        background({
            val name = try {
                session.withOutbox { it.identity.name }
            } catch (expected: SessionLockedException) {
                ""
            }
            name to vault.windowsAccount.isEnabled()
        }) { (name, enabled) ->
            mutableState.value = SettingsUiState(
                open = true,
                deviceName = name,
                windowsAccountAvailable = vault.windowsAccount.isAvailable,
                windowsAccountEnabled = enabled,
                theme = theme.mode.value,
            )
            languageSetting.load()
        }
    }

    /** Light, dark or follow Windows: shown at once, then stored (a failed write keeps it for this run). */
    fun selectTheme(mode: ThemeMode) {
        mutableState.update { it.copy(theme = mode, message = null) }
        background({
            try {
                theme.select(mode)
                null
            } catch (expected: IOException) {
                SettingsMessage.Failed
            }
        }) { message -> if (message != null) mutableState.update { it.copy(message = message) } }
    }

    fun close() {
        mutableState.value = SettingsUiState()
    }

    /** The lockout left, in ms (0 when none), as on the lock screen (SPEC 4.2; review 7e-D L3). */
    val remainingLockoutMs: () -> Long = {
        val lockedOut = state.value.message as? SettingsMessage.LockedOut
        if (lockedOut == null) 0L else (lockedOut.untilMs - clock.nowMs()).coerceAtLeast(0L)
    }

    fun showPage(page: SettingsPage) = mutableState.update { it.copy(page = page, message = null) }

    fun setDeviceName(name: String) = mutableState.update { it.copy(deviceName = name, message = null) }

    fun saveDeviceName() {
        val name = state.value.deviceName
        if (DeviceNames.normalize(name) == null) {
            mutableState.update { it.copy(message = SettingsMessage.BadDeviceName) }
            return
        }
        run {
            try {
                session.withOutbox { it.renameDevice(name) }
                SettingsMessage.Saved
            } catch (expected: OutboxException) {
                SettingsMessage.Failed
            }
        }
    }

    /** The dialog calls this and then wipes its fields at once. */
    fun changePassword(old: CharSequence, new: CharSequence) {
        val o = old.toString()
        val n = new.toString()
        run {
            try {
                toMessage(vault.changePassword(o, n))
            } catch (expected: VaultException.PasswordTooShort) {
                SettingsMessage.WeakPassword
            } catch (expected: VaultException.PasswordTooWeak) {
                SettingsMessage.WeakPassword
            }
        }
    }

    /** The dialog calls this and then wipes its field at once. */
    fun enableWindowsAccount(password: CharSequence) {
        val p = password.toString()
        run {
            try {
                toMessage(vault.windowsAccount.enable(p))
            } catch (e: WindowsAccountKeyException) {
                SettingsMessage.WindowsAccountFailed(e.errorCode)
            }
        }
    }

    fun disableWindowsAccount() = run {
        vault.windowsAccount.disable()
        SettingsMessage.Saved
    }

    private fun toMessage(result: ChangeResult): SettingsMessage = when (result) {
        ChangeResult.Changed -> SettingsMessage.Saved
        ChangeResult.WrongPassword -> SettingsMessage.WrongPassword
        is ChangeResult.LockedOut -> SettingsMessage.LockedOut(clock.nowMs() + result.remainingMs)
        ChangeResult.SessionLocked -> SettingsMessage.Failed
        ChangeResult.CounterBusy -> SettingsMessage.FileBusy
    }

    /** Runs [work] in the background; on success the dialog goes back to its main page with fresh values. */
    private fun run(work: () -> SettingsMessage) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        background({
            val message = try {
                work()
            } catch (expected: CryptoException) {
                SettingsMessage.Failed
            } catch (expected: IOException) {
                SettingsMessage.Failed
            }
            message to vault.windowsAccount.isEnabled()
        }) { (message, enabled) ->
            mutableState.update {
                it.copy(
                    busy = false,
                    message = message,
                    windowsAccountEnabled = enabled,
                    page = if (message == SettingsMessage.Saved) SettingsPage.MAIN else it.page,
                )
            }
        }
    }
}
