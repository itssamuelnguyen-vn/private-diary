package app.privatediary.desktop.ui

import app.privatediary.desktop.outbox.ImageNormalizer
import app.privatediary.desktop.outbox.OutboxExporter
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DataDirectoryException
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.InstanceLock
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.desktop.security.ProtectionGap
import app.privatediary.desktop.security.ProtectionStatus
import app.privatediary.desktop.security.SensitiveClipboard
import app.privatediary.desktop.security.SessionState
import app.privatediary.desktop.ui.lock.KeyMissingViewModel
import app.privatediary.desktop.ui.lock.LockViewModel
import app.privatediary.desktop.ui.lock.OutboxProblemViewModel
import app.privatediary.desktop.ui.main.MainViewModel
import app.privatediary.desktop.ui.onboarding.SetupViewModel
import app.privatediary.desktop.ui.theme.SystemTheme
import app.privatediary.desktop.ui.theme.ThemeController
import app.privatediary.desktop.ui.theme.ThemePreferenceStore
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The instance lock, or the screen saying why it could not be taken (SPEC 5.5: one process per directory). */
private fun acquire(directory: DataDirectory): Pair<InstanceLock?, Screen?> = try {
    directory.acquireInstanceLock() to null
} catch (expected: DataDirectoryException.AlreadyRunning) {
    null to Screen.AlreadyRunning
} catch (expected: IOException) {
    null to Screen.CannotStart
}

/** What the app needs from the outside world; `Main` builds the real one, tests a fake one. */
class AppEnvironment(
    /** Null when `%LOCALAPPDATA%` is unusable. */
    val dataDirectory: DataDirectory?,
    val session: DesktopSession,
    val vaultFactory: (InstanceLock) -> DesktopVault,
    val clipboard: SensitiveClipboard,
    val clock: MonotonicClock,
    /** Windows protections that could not be turned on (review 7e-D L7). */
    val protection: ProtectionStatus = ProtectionStatus(),
    val defaultDeviceName: String,
    val exporter: OutboxExporter = OutboxExporter(),
    val images: ImageNormalizer = ImageNormalizer(),
    val zone: () -> ZoneId = ZoneId::systemDefault,
    val today: () -> java.time.LocalDate = java.time.LocalDate::now,
    /** App language (ui_language.json in the data directory), applied at the next start. */
    val language: LanguagePreferenceStore =
        LanguagePreferenceStore(dataDirectory?.root?.resolve(LanguagePreferenceStore.FILE_NAME)),
    /** Theme choice (ui_settings.json in the data directory) and Windows' mode. */
    val theme: ThemeController = ThemeController(
        ThemePreferenceStore(dataDirectory?.root?.resolve(ThemePreferenceStore.FILE_NAME)),
        SystemTheme.Fixed(),
    ),
)

/** The screen shown (startup table of SPEC 6.5, the lock screen, the main screen). */
sealed interface Screen {
    /** SPEC 5.5: the data directory is inside OneDrive; nothing goes on until the user confirms (every start). */
    class OneDriveWarning(val folder: String) : Screen

    data object NoDataDirectory : Screen

    data object AlreadyRunning : Screen

    data object CannotStart : Screen

    class Setup(val model: SetupViewModel) : Screen

    class Lock(val model: LockViewModel) : Screen

    class KeyMissing(val model: KeyMissingViewModel) : Screen

    class OutboxProblem(val model: OutboxProblemViewModel) : Screen

    /** The keyfile cannot be used: damaged both copies, or written by a newer app. Nothing to do but report. */
    class KeyfileProblem(val newerVersion: Boolean) : Screen

    class Main(val model: MainViewModel) : Screen
}

/**
 * The app's screen flow (SPEC 4.1 table adapted in 6.5, 5.1, 5.5). It owns the instance lock and the vault once
 * taken, and goes back to the lock screen whenever the session locks (any reason, any thread): the main screen and
 * everything it held are dropped at once (SPEC 5.5 "xoá nội dung trên màn hình"), and the clipboard is cleared if it
 * still holds a copy from the app.
 */
class AppController(
    private val env: AppEnvironment,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val mutableScreen = MutableStateFlow<Screen>(Screen.CannotStart)
    private var instanceLock: InstanceLock? = null
    private var vault: DesktopVault? = null

    /** The main screen while unlocked, and what a lock passes to the next unlock (SPEC 5.2). */
    private val mainSlot = MainScreenSlot()

    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()

    /** Closing the window without losing text (SPEC 5.2). */
    val closing = CloseGuard(
        env.session, scope, io, { mainSlot.current }, { mainSlot.holdsUnsavedText },
        { mainSlot.current?.discards?.pendingSteps() ?: mainSlot.pendingDiscards },
    )

    /** The theme of every screen, the lock screen included. */
    val theme: ThemeController get() = env.theme

    /** Windows protections that are not on (review 7e-D L7): every screen warns while any is missing. */
    val protectionGaps: StateFlow<Set<ProtectionGap>> get() = env.protection.gaps

    /**
     * Between choosing the screen after an unlock or a setup ([showMain]) and a lock dropping it ([onLocked]): each
     * runs whole, so a lock never falls between the check of the session and the opening of the main screen.
     */
    private val screenGuard = Any()

    /** For tests: runs inside [showMain], after the session was checked and before the main screen opens. */
    internal var beforeMainOpens: () -> Unit = {}

    init {
        env.session.addLockListener(::onLocked)
        // SPEC 5.2, 5.5: the editor's unsaved text is written when the app locks, before the outbox closes.
        env.session.addSaveStep(mainSlot::saveStep)
    }

    /** First screen: the OneDrive warning if needed, otherwise straight on. */
    fun start() {
        val directory = env.dataDirectory
        mutableScreen.value = when {
            directory == null -> Screen.NoDataDirectory
            directory.needsConfirmation -> Screen.OneDriveWarning(checkNotNull(directory.oneDriveRoot))
            else -> open(directory)
        }
    }

    /** The user accepted the OneDrive warning (asked again on every start). */
    fun confirmOneDrive() {
        env.dataDirectory?.let { mutableScreen.value = open(it) }
    }

    /** Closing the window: lock (saves the draft, wipes the keys), wait a little for that, release the lock. */
    fun shutDown() {
        env.session.lock(LockReason.USER)
        env.session.awaitCleanup(SHUTDOWN_WAIT_MS)
        instanceLock?.close()
        instanceLock = null
    }

    private fun open(directory: DataDirectory): Screen {
        val (lock, failure) = acquire(directory)
        return if (lock == null) failure ?: Screen.CannotStart else route(lock)
    }

    private fun route(lock: InstanceLock): Screen {
        instanceLock = lock
        val v = env.vaultFactory(lock)
        vault = v
        return when (v.startupState()) {
            DesktopVault.StartupState.NeedsSetup -> setupScreen(v)
            DesktopVault.StartupState.Locked -> lockScreen(v, null)
            DesktopVault.StartupState.KeyMissing -> Screen.KeyMissing(
                KeyMissingViewModel(v, scope, io) { mutableScreen.value = setupScreen(v) },
            )
        }
    }

    private fun setupScreen(v: DesktopVault) = Screen.Setup(
        SetupViewModel(v, scope, io, env.defaultDeviceName, v.windowsAccount.isAvailable, ::showMain),
    )

    private fun lockScreen(v: DesktopVault, reason: LockReason?) =
        Screen.Lock(LockViewModel(v, scope, io, env.clock, reason, ::afterUnlock))

    /** Routes a final unlock result (the lock screen keeps the ones it shows itself). */
    private fun afterUnlock(result: DesktopVault.UnlockResult) {
        val v = vault ?: return
        if (result == DesktopVault.UnlockResult.Unlocked) return showMain()
        mutableScreen.value = when (result) {
            DesktopVault.UnlockResult.OutboxMissing,
            DesktopVault.UnlockResult.OutboxDamaged,
            DesktopVault.UnlockResult.OutboxFromNewerVersion,
            -> Screen.OutboxProblem(
                OutboxProblemViewModel(v, scope, io, result, env.defaultDeviceName, ::afterUnlock) {
                    mutableScreen.value = lockScreen(v, null)
                },
            )
            DesktopVault.UnlockResult.KeyfileDamaged,
            DesktopVault.UnlockResult.KeyfileMissing,
            -> Screen.KeyfileProblem(newerVersion = false)
            DesktopVault.UnlockResult.KeyfileFromNewerVersion -> Screen.KeyfileProblem(newerVersion = true)
            else -> mutableScreen.value
        }
    }

    /** After setup: the main screen, or the lock screen if a lock came while the KDF ran (SPEC 6.6). */
    private fun showMain() {
        synchronized(screenGuard) {
            val v = vault ?: return
            val unlocked = env.session.state.value == SessionState.UNLOCKED
            if (unlocked) beforeMainOpens()
            mutableScreen.value = if (unlocked) mainScreen() else lockScreen(v, null)
        }
    }

    private fun mainScreen(): Screen = Screen.Main(
        mainSlot.open { reopenId, unsaved, discards ->
            MainViewModel(env, checkNotNull(vault), scope, io, reopenId, unsaved, discards)
        },
    )

    /** The main screen now, for tests: null while locked. */
    internal val mainScreenModel: MainViewModel? get() = mainSlot.current

    /** For tests: whether text a lock could not save is waiting for the next unlock. */
    internal val holdsUnsavedText: Boolean get() = mainSlot.holdsUnsavedText

    /** For tests: whether discards a lock could not finish are waiting for the next unlock. */
    internal val holdsPendingDiscards: Boolean get() = mainSlot.holdsPendingDiscards

    /** Session lock listener: runs on the thread that locked; the screen state is thread-safe. */
    private fun onLocked(reason: LockReason) {
        env.clipboard.clearIfOursSoon()
        val v = vault ?: return
        synchronized(screenGuard) {
            val current = mutableScreen.value
            try {
                // The main screen is dropped now; its editor text only until the save step has written it.
                mainSlot.drop()
            } finally {
                // Even if dropping failed: a locked session never keeps showing the main screen.
                if (current is Screen.Main || current is Screen.Lock || current is Screen.OutboxProblem) {
                    mutableScreen.value = lockScreen(v, reason)
                }
            }
        }
    }

    private companion object {
        const val SHUTDOWN_WAIT_MS = 3_000L
    }
}
