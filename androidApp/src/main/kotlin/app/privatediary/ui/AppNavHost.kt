package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import app.privatediary.data.EntryStore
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
import app.privatediary.domain.StartRoute
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.VerifyBackup
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.Restore
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.UnlockInteractor
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.MonotonicClock
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.photos.PhotosStoppedNotice
import app.privatediary.ui.search.SearchScreen
import app.privatediary.ui.search.SearchViewModel
import app.privatediary.ui.settings.SettingsNav
import app.privatediary.ui.settings.SettingsScreen
import app.privatediary.ui.settings.SettingsSources
import app.privatediary.ui.theme.ThemePreferenceStore
import app.privatediary.ui.tags.TagsScreen
import app.privatediary.ui.tags.TagsViewModel
import app.privatediary.ui.timeline.TimelineNav
import app.privatediary.ui.timeline.TimelineScreen
import app.privatediary.ui.timeline.TimelineViewModel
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

/** The photos of entry [entryId], full screen, starting at [index] (SPEC 4.5): ids only, never image data. */
@Serializable internal data class PhotoViewer(val entryId: String, val index: Int)

/** [id] null: a new entry. Only the id is ever in a route or saved state, never content (SPEC 4.4). */
@Serializable internal data class Editor(val id: String? = null)
@Serializable internal data object Tags

/** Search (SPEC 4.7): what is typed is never in the route or in saved state. */
@Serializable internal data object Search
@Serializable internal data object Trash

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
    val photos: PhotoActions,
    val photoLoader: PhotoLoader,
)

/** [nav] is a parameter only so the instrumented tests can inspect the back stack. */
@Composable
fun AppNavHost(nav: NavHostController = rememberNavController()) {
    val deps = Deps(
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
        koinInject(), koinInject(),
    )
    // Not lifecycle-aware on purpose (finding 6): the state must be current even while the app is in the background.
    val state by deps.session.state.collectAsState()
    val start: Any = remember {
        when {
            deps.session.state.value == SessionState.Unlocked -> homeOrDatabaseMissing(deps.database)
            deps.onboarding.hasPendingSetup -> ShowRecoveryKey
            else -> when (deps.startup.route()) {
                StartRoute.LOCK -> Lock
                StartRoute.KEY_MISSING -> KeyMissing
                StartRoute.ONBOARDING -> Intro
            }
        }
    }
    LeaveProtectedScreensOnLock(nav, deps.session)
    FollowSession(nav, state, deps.database)
    NavHost(nav, startDestination = start) {
        onboardingGraph(nav, deps, state)
        lockGraph(nav, deps)
        unlockedGraph(nav, deps, state)
    }
}

/**
 * After an unlock, go home, or to "diary data not found" when the database file is gone (SPEC 4.1, 6.2: never
 * created silently); a protected route restored after process death goes to the lock screen.
 */
@Composable
private fun FollowSession(nav: NavHostController, state: SessionState, database: DiaryDatabaseFile) {
    LaunchedEffect(state) {
        val current = nav.currentDestination ?: return@LaunchedEffect
        val onLockScreens = current.hasRoute(Lock::class) || current.hasRoute(RecoveryUnlock::class)
        when {
            state == SessionState.Locked -> leaveProtectedScreens(nav)
            onLockScreens -> nav.goTo(homeOrDatabaseMissing(database))
        }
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
    composable<ConfirmRecoveryKey> {
        val vm = viewModel { OnboardingViewModel(onboarding) }
        if (onboarding.hasPendingSetup) {
            ConfirmRecoveryScreen(
                vm,
                onboarding.confirmationIndices(),
                onBack = { nav.popBackStack() },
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
        val vm = viewModel { LockViewModel(deps.unlock, deps.bio, deps.clock) }
        LockScreen(vm, onUseRecoveryKey = { nav.navigate(RecoveryUnlock) })
    }
    composable<RecoveryUnlock> {
        val vm = viewModel { RecoveryUnlockViewModel(deps.unlock) }
        RecoveryUnlockScreen(vm, deps.policy, onBack = { nav.popBackStack() })
    }
}

private fun NavGraphBuilder.unlockedGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    databaseMissingGraph(nav, deps, state)
    composable<Home> {
        Protected(state) {
            val timelineVm = viewModel { TimelineViewModel(deps.entries, deps.tags) }
            TimelineScreen(
                timelineVm,
                TimelineNav(
                    onOpen = { nav.navigate(EntryView(it)) },
                    onNew = { nav.navigate(Editor()) },
                    onSearch = { nav.navigate(Search) },
                    onSettings = { nav.navigate(Settings) },
                    onTags = { nav.navigate(Tags) },
                    onTrash = { nav.navigate(Trash) },
                ),
                deps.photoLoader,
            ) {
                // The first screen after an unlock: a picker or photos left by the lock are reported here, once.
                PickerLockNotice()
                PhotosStoppedNotice(deps.photos::takeStoppedNotice)
            }
        }
    }
    entryGraph(nav, deps, state)
    composable<Search> {
        Protected(state) {
            val vm = viewModel { SearchViewModel(deps.entries, deps.tags) }
            SearchScreen(
                vm,
                deps.photoLoader,
                onBack = { nav.popBackStack() },
                onOpen = { nav.navigate(EntryView(it)) },
            )
        }
    }
    composable<Tags> {
        Protected(state) {
            val vm = viewModel { TagsViewModel(deps.tags) }
            TagsScreen(vm, onBack = { nav.popBackStack() })
        }
    }
    composable<Trash> {
        Protected(state) {
            val vm = viewModel { TrashViewModel(deps.entries) }
            TrashScreen(vm, onBack = { nav.popBackStack() })
        }
    }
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
    // Settings (SPEC 4.15), opened from the timeline's top bar.
    composable<Settings> {
        Protected(state) {
            SettingsScreen(
                SettingsSources(
                    deps.bio,
                    deps.themes,
                    backupInterrupted = deps.manualBackup::hasInterrupted,
                    restoreInterrupted = deps.restore::takeInterrupted,
                    importInterrupted = deps.importPackage::takeInterrupted,
                    lastBackup = deps.autoBackup::lastBackup,
                ),
                SettingsNav(
                    onBack = { nav.popBackStack() },
                    onBackup = { nav.navigate(Backup) },
                    onLock = { deps.session.lock() },
                    onChangePassword = { nav.navigate(ChangePassword) },
                    onEnableBio = { nav.navigate(EnableBiometricSettings) },
                    onTags = { nav.navigate(Tags) },
                    onTrash = { nav.navigate(Trash) },
                    onImport = { nav.navigate(ImportTransferPackage) },
                ),
            )
        }
    }
    // Phase 5d: import a transfer package (SPEC 5.4), in both flavors.
    composable<ImportTransferPackage> {
        Protected(state) {
            val vm = viewModel { ImportPackageViewModel(deps.importPackage) }
            ImportPackageScreen(vm, onBack = { nav.popBackStack() })
        }
    }
    composable<ChangePassword> {
        Protected(state) {
            val vm = viewModel { ChangePasswordViewModel(deps.unlock) }
            ChangePasswordScreen(vm, deps.policy, onDone = { nav.popBackStack() })
        }
    }
    composable<EnableBiometricSettings> {
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            EnableBiometricScreen(vm, deps.bio, null, onboarding = false, onDone = { nav.popBackStack() })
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
    composable<Backup> {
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
                onBack = { nav.popBackStack() },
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
                onDone = { if (afterSetup) nav.goTo(Home) else nav.popBackStack() },
                // After setup there is nothing to go back to: "Bỏ qua, dùng nhật ký trống" leads on.
                onBack = if (afterSetup) null else ({ nav.popBackStack() }),
            )
        }
    }
}
