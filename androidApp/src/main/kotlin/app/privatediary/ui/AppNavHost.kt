package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.data.LockSettings
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.IncomingPackage
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.domain.WipeDiary
import app.privatediary.data.TemplateStore
import app.privatediary.domain.Reminders
import app.privatediary.ui.theme.AppFontScale
import app.privatediary.ui.theme.LocalDisplaySettings
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import app.privatediary.data.EntryStore
import app.privatediary.data.InsightsStore
import app.privatediary.data.TagStore
import app.privatediary.domain.AutosaveRegistry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.VerifyBackup
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.Restore
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.UnlockInteractor
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.MonotonicClock
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.editor.EditorScreen
import app.privatediary.ui.editor.EditorViewModel
import app.privatediary.ui.editor.RecoveredTextNotice
import app.privatediary.ui.editor.recoveredTitle
import app.privatediary.ui.entry.EntryScreen
import app.privatediary.ui.entry.EntryViewModel
import app.privatediary.ui.theme.ThemePreferenceStore
import app.privatediary.ui.tags.TagsScreen
import app.privatediary.ui.tags.TagsViewModel
import app.privatediary.ui.trash.TrashScreen
import app.privatediary.ui.trash.TrashViewModel
import app.privatediary.ui.lock.DatabaseMissingScreen
import app.privatediary.ui.lock.DatabaseMissingViewModel
import app.privatediary.ui.lock.LockScreen
import app.privatediary.ui.lock.LockViewModel
import app.privatediary.ui.lock.RecoveryUnlockScreen
import app.privatediary.ui.lock.RecoveryUnlockViewModel
import app.privatediary.ui.onboarding.ConfirmRecoveryScreen
import app.privatediary.ui.onboarding.CreatePasswordScreen
import app.privatediary.ui.onboarding.IntroScreen
import app.privatediary.ui.onboarding.KeyMissingScreen
import app.privatediary.ui.onboarding.KeyMissingViewModel
import app.privatediary.ui.onboarding.OnboardingViewModel
import app.privatediary.ui.onboarding.RecoveryKeyScreen
import app.privatediary.ui.backup.AutoBackupViewModel
import app.privatediary.ui.export.ExportInterruptedNotice
import app.privatediary.ui.backup.BackupScreen
import app.privatediary.ui.backup.RestoreScreen
import app.privatediary.ui.backup.RestoreViewModel
import app.privatediary.ui.transfer.ImportPackageScreen
import app.privatediary.ui.transfer.ImportPackageViewModel
import app.privatediary.ui.backup.BackupViewModel
import app.privatediary.ui.backup.VerifyBackupViewModel
import app.privatediary.ui.settings.ChangePasswordScreen
import app.privatediary.ui.settings.ChangePasswordViewModel
import app.privatediary.ui.settings.EnableBiometricScreen
import app.privatediary.ui.settings.ReauthViewModel
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import kotlinx.coroutines.flow.MutableStateFlow

@Serializable internal data object Intro
@Serializable internal data object CreatePassword
@Serializable internal data object ShowRecoveryKey
@Serializable internal data object ConfirmRecoveryKey
@Serializable internal data object EnableBiometric
@Serializable internal data object Lock
@Serializable internal data object RecoveryUnlock

/** Database without keyfile (SPEC 4.1, 6.2): public, shown before any unlock. */
@Serializable internal data object KeyMissing

/** Keyfile without database (SPEC 4.1, 6.2): protected, shown right after the unlock. */
@Serializable internal data object DatabaseMissing
@Serializable internal data object Home
@Serializable internal data object Settings
@Serializable internal data object ChangePassword
@Serializable internal data object Backup
@Serializable internal data class RestoreBackup(val afterSetup: Boolean = false)
@Serializable internal data object ImportTransferPackage
@Serializable internal data object EnableBiometricSettings
@Serializable internal data class EntryView(val id: String)

/**
 * [id] null: a new entry, about [date] (`YYYY-MM-DD`, from the calendar) or today. [unsaved]: shows the text the last
 * lock could not save, which waits in RAM. Only these are ever in a route or saved state, never content (SPEC 4.4).
 */
@Serializable
internal data class Editor(val id: String? = null, val date: String? = null, val unsaved: Boolean = false)
@Serializable internal data object Tags

/** Calendar (SPEC 4.6) and statistics (SPEC 4.9). */
@Serializable internal data object Calendar
@Serializable internal data object Stats

/** Search (SPEC 4.7): what is typed is never in the route or in saved state. */
@Serializable internal data object Search
@Serializable internal data object Trash

/** Templates (SPEC 4.4, 4.15): the list, and one of them ([id] null: a new one; [unsaved] as for [Editor]). */
@Serializable internal data object Templates
@Serializable internal data class TemplateEdit(val id: String? = null, val unsaved: Boolean = false)

/** Security settings with a screen of their own (SPEC 4.2, 4.15). */
@Serializable internal data object CreateRecoveryKey
@Serializable internal data object WipeAfterFailures
@Serializable internal data object DeleteAll

/** Everything is being deleted (SPEC 4.1, 4.15): public, there is nothing left to unlock. */
@Serializable internal data object Wiping

/** The services the screens need, resolved once from Koin. */
internal class Deps(
    val session: SessionManager,
    val onboarding: OnboardingInteractor,
    val unlock: UnlockInteractor,
    val bio: BiometricInteractor,
    val policy: PasswordPolicy,
    val clock: MonotonicClock,
    val entries: EntryStore,
    val tags: TagStore,
    val insights: InsightsStore,
    val templates: TemplateStore,
    val display: DisplaySettingsStore,
    val reminders: Reminders,
    val autosave: AutosaveRegistry,
    val startup: StartupCheck,
    val database: DiaryDatabaseFile,
    val manualBackup: ManualBackup,
    val verifyBackup: VerifyBackup,
    val kekCopies: KekCopyKeeper,
    val restore: Restore,
    val importPackage: ImportPackage,
    val autoBackup: AutoBackupSetup,
    val themes: ThemePreferenceStore,
    val lockSettings: LockSettings,
    val newRecoveryKey: NewRecoveryKey,
    val wipe: WipeDiary,
    val secureSettings: SecureSettingsStore,
    val export: ExportMarkdown,
    val incoming: IncomingPackage,
)

/** [nav] is a parameter only so the instrumented tests can inspect the back stack. */
@Composable
fun AppNavHost(nav: NavHostController = rememberNavController()) {
    val deps = Deps(
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(),
    )
    // Not lifecycle-aware on purpose (finding 6): the state must be current even while the app is in the background.
    val state by deps.session.state.collectAsState()
    val start: Any = remember {
        when {
            deps.session.state.value == SessionState.Unlocked -> homeOrDatabaseMissing(deps.database)
            deps.onboarding.hasPendingSetup -> ShowRecoveryKey
            else -> deps.startup.startScreen()
        }
    }
    LeaveProtectedScreensOnLock(nav, deps.session)
    // After an unlock, once the diary is there and text the lock could not save is back on the screen.
    val settled = remember { MutableStateFlow(false) }
    FollowSession(nav, state, deps, settled)
    FollowWipe(nav, deps.wipe, deps.startup, onFinished = {
        deps.newRecoveryKey.forgetDropped()
        deps.export.forgetInterrupted()
        deps.incoming.forget()
    })
    FollowIncomingPackage(nav, deps.incoming, deps.session, settled)
    val display by deps.display.current.collectAsState()
    LaunchedEffect(state) { if (state == SessionState.Unlocked && deps.database.exists()) deps.display.load() }
    CompositionLocalProvider(LocalDisplaySettings provides display) {
        AppFontScale {
            NavHost(nav, startDestination = start) {
                onboardingGraph(nav, deps, state)
                lockGraph(nav, deps)
                wipingGraph(deps.wipe)
                unlockedGraph(nav, deps, state)
            }
            DroppedKeyNotice(deps.newRecoveryKey, state)
            RecoveredTextNotice(deps.autosave, state)
            ExportInterruptedNotice(deps.export, state, ready = deps.database.exists())
        }
    }
}

/**
 * After an unlock, go home, or to "diary data not found" when the database file is gone (SPEC 4.1, 6.2: never
 * created silently); a protected route restored after process death goes to the lock screen.
 */
@Composable
private fun FollowSession(
    nav: NavHostController,
    state: SessionState,
    deps: Deps,
    settled: MutableStateFlow<Boolean>,
) {
    LaunchedEffect(state) {
        settled.value = false
        val current = nav.currentDestination
        val onLockScreens = current?.hasRoute(Lock::class) == true || current?.hasRoute(RecoveryUnlock::class) == true
        when {
            state == SessionState.Locked -> leaveProtectedScreens(nav)
            onLockScreens -> {
                nav.goTo(homeOrDatabaseMissing(deps.database))
                if (deps.database.exists()) resumeUnsavedText(nav, deps.autosave)
            }
        }
        settled.value = state == SessionState.Unlocked
    }
}

/** After a new setup: the restore screen if the user chose "Khôi phục từ backup", else the empty diary. */
private fun afterSetup(onboarding: OnboardingInteractor): Any =
    if (onboarding.restoreAfterSetup) {
        onboarding.restoreAfterSetup = false
        RestoreBackup(afterSetup = true)
    } else {
        Home
    }

private fun homeOrDatabaseMissing(database: DiaryDatabaseFile): Any = if (database.exists()) Home else DatabaseMissing

private fun NavGraphBuilder.onboardingGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    val onboarding = deps.onboarding
    composable<Intro> {
        IntroScreen(
            onContinue = {
                onboarding.restoreAfterSetup = false
                nav.navigate(CreatePassword)
            },
            onRestore = {
                onboarding.restoreAfterSetup = true
                nav.navigate(CreatePassword)
            },
        )
    }
    composable<CreatePassword> {
        val vm = viewModel { OnboardingViewModel(onboarding) }
        CreatePasswordScreen(vm, deps.policy, onReady = { nav.navigate(ShowRecoveryKey) })
    }
    composable<ShowRecoveryKey> {
        val vm = viewModel { OnboardingViewModel(onboarding) }
        if (onboarding.hasPendingSetup) {
            RecoveryKeyScreen(onboarding, vm, onContinue = { nav.navigate(ConfirmRecoveryKey) })
        }
    }
    composable<ConfirmRecoveryKey> { entry ->
        val vm = viewModel { OnboardingViewModel(onboarding) }
        if (onboarding.hasPendingSetup) {
            ConfirmRecoveryScreen(
                vm,
                onboarding.confirmationIndices(),
                onBack = { nav.back(entry) },
                onConfirmed = {
                    val bio = BiometricUnlock.isStrongAvailable(nav.context)
                    nav.goTo(if (bio) EnableBiometric else afterSetup(onboarding))
                },
            )
        }
    }
    composable<EnableBiometric> {
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            // Onboarding step 5: the password was set seconds ago, so a one-time grant replaces re-typing it.
            val grant = remember { onboarding.takeBiometricGrant() }
            EnableBiometricScreen(
                vm,
                deps.bio,
                grant,
                onboarding = true,
                onDone = { nav.goTo(afterSetup(onboarding)) },
            )
        }
    }
}

private fun NavGraphBuilder.lockGraph(nav: NavHostController, deps: Deps) {
    composable<KeyMissing> {
        val vm = viewModel { KeyMissingViewModel(deps.startup) }
        KeyMissingScreen(
            vm.busy,
            vm.errorCode,
            onWipe = { vm.wipe { nav.goTo(Intro) } },
            onRestore = {
                vm.wipe {
                    deps.onboarding.restoreAfterSetup = true
                    nav.goTo(CreatePassword)
                }
            },
        )
    }
    composable<Lock> {
        val vm = viewModel {
            LockViewModel(
                deps.unlock,
                deps.bio,
                deps.clock,
                wiping = deps.wipe.inProgress,
                takeRefusedWipe = deps.wipe::takeRefused,
            )
        }
        LockScreen(vm, onUseRecoveryKey = { nav.navigate(RecoveryUnlock) })
    }
    composable<RecoveryUnlock> { entry ->
        val vm = viewModel { RecoveryUnlockViewModel(deps.unlock) }
        RecoveryUnlockScreen(vm, deps.policy, onBack = { nav.back(entry) })
    }
}

private fun NavGraphBuilder.unlockedGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    databaseMissingGraph(nav, deps, state)
    tabsGraph(nav, deps, state)
    composable<EntryView> { entry ->
        Protected(state) {
            val id = entry.toRoute<EntryView>().id
            val vm = viewModel { EntryViewModel(id, deps.entries, deps.tags) }
            EntryScreen(
                vm,
                onEdit = { nav.navigate(Editor(id)) },
                onBack = { nav.back(entry) },
                onExport = { nav.navigate(Export(id)) },
            )
        }
    }
    composable<Editor> { entry ->
        Protected(state) {
            val route = entry.toRoute<Editor>()
            val vm = viewModel {
                EditorViewModel(
                    route.id,
                    deps.entries,
                    deps.tags,
                    deps.autosave,
                    createSavedStateHandle(),
                    initialDate = route.date?.let(DateLabels::parse),
                    resumeUnsaved = route.unsaved,
                    recoveredTitle = recoveredTitle(nav.context),
                    templateStore = deps.templates,
                )
            }
            EditorScreen(vm, onDone = { nav.back(entry) })
        }
    }
    composable<Tags> { entry ->
        Protected(state) {
            val vm = viewModel { TagsViewModel(deps.tags) }
            TagsScreen(vm, onBack = { nav.back(entry) })
        }
    }
    composable<Trash> { entry ->
        Protected(state) {
            val vm = viewModel { TrashViewModel(deps.entries) }
            TrashScreen(vm, onBack = { nav.back(entry) })
        }
    }
    templatesGraph(nav, deps, state)
    unlockedSettingsGraph(nav, deps, state)
}

/** Keyfile without database (SPEC 4.1, 6.2): after the unlock, an empty database only if the user agrees. */
private fun NavGraphBuilder.databaseMissingGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<DatabaseMissing> {
        Protected(state) {
            val vm = viewModel { DatabaseMissingViewModel(deps.database) }
            DatabaseMissingScreen(
                vm.busy,
                vm.errorCode,
                onCreate = { vm.create { nav.goTo(Home) } },
                onLock = { deps.session.lock() },
            )
        }
    }
}

private fun NavGraphBuilder.unlockedSettingsGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    backupGraph(nav, deps, state)
    securityGraph(nav, deps, state)
    exportAndAboutGraph(nav, deps, state)
    // Phase 5d: import a transfer package (SPEC 5.4), in both flavors.
    composable<ImportTransferPackage> { entry ->
        Protected(state) {
            val vm = viewModel { ImportPackageViewModel(deps.importPackage) }
            TakeIncomingPackage(deps.incoming, vm)
            ImportPackageScreen(vm, onBack = { nav.back(entry) })
        }
    }
    composable<ChangePassword> { entry ->
        Protected(state) {
            val vm = viewModel { ChangePasswordViewModel(deps.unlock) }
            ChangePasswordScreen(vm, deps.policy, onDone = { nav.back(entry) })
        }
    }
    composable<EnableBiometricSettings> { entry ->
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            EnableBiometricScreen(vm, deps.bio, null, onboarding = false, onDone = { nav.back(entry) })
        }
    }
}

/**
 * Draws nothing while locked, so no frame of a protected screen is shown before the navigation to Lock. Protected
 * screens get their ViewModels inside this block: once locked, nothing touches the (destroyed) entry's store.
 */
@Composable
internal fun Protected(state: SessionState, content: @Composable () -> Unit) {
    if (state == SessionState.Unlocked) content()
}

/** Backup and restore (SPEC 4.13, 7), opened from Settings. */
private fun NavGraphBuilder.backupGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<Backup> { entry ->
        Protected(state) {
            val vm = viewModel { BackupViewModel(deps.manualBackup, deps.unlock, deps.kekCopies) }
            val verifyVm = viewModel { VerifyBackupViewModel(deps.verifyBackup) }
            val autoVm = viewModel {
                AutoBackupViewModel(deps.autoBackup, deps.manualBackup, deps.unlock, deps.kekCopies)
            }
            BackupScreen(
                vm,
                verifyVm,
                autoVm,
                deps.policy,
                onRestore = { nav.navigate(RestoreBackup()) },
                onBack = { nav.back(entry) },
            )
        }
    }
    composable<RestoreBackup> { entry ->
        Protected(state) {
            val afterSetup = entry.toRoute<RestoreBackup>().afterSetup
            val vm = viewModel { RestoreViewModel(deps.restore) }
            RestoreScreen(
                vm,
                afterSetup,
                onDone = { if (afterSetup) nav.goTo(Home) else nav.back(entry) },
                // After setup there is nothing to go back to: "Bỏ qua, dùng nhật ký trống" leads on.
                onBack = if (afterSetup) null else ({ nav.back(entry) }),
            )
        }
    }
}
