package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.UnlockInteractor
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.MonotonicClock
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.home.HomeScreen
import app.privatediary.ui.lock.LockScreen
import app.privatediary.ui.lock.LockViewModel
import app.privatediary.ui.lock.RecoveryUnlockScreen
import app.privatediary.ui.lock.RecoveryUnlockViewModel
import app.privatediary.ui.onboarding.ConfirmRecoveryScreen
import app.privatediary.ui.onboarding.CreatePasswordScreen
import app.privatediary.ui.onboarding.IntroScreen
import app.privatediary.ui.onboarding.OnboardingViewModel
import app.privatediary.ui.onboarding.RecoveryKeyScreen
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
@Serializable internal data object Home
@Serializable internal data object ChangePassword
@Serializable internal data object EnableBiometricSettings

/** The services the screens need, resolved once from Koin. */
private class Deps(
    val session: SessionManager,
    val onboarding: OnboardingInteractor,
    val unlock: UnlockInteractor,
    val bio: BiometricInteractor,
    val policy: PasswordPolicy,
    val clock: MonotonicClock,
)

/** [nav] is a parameter only so the instrumented tests can inspect the back stack. */
@Composable
fun AppNavHost(nav: NavHostController = rememberNavController()) {
    val deps = Deps(koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject())
    val keyfiles = koinInject<KeyfileGateway>()
    // Not lifecycle-aware on purpose (finding 6): the state must be current even while the app is in the background.
    val state by deps.session.state.collectAsState()
    val start: Any = remember {
        when {
            deps.session.state.value == SessionState.Unlocked -> Home
            deps.onboarding.hasPendingSetup -> ShowRecoveryKey
            keyfiles.exists() -> Lock
            else -> Intro
        }
    }
    LeaveProtectedScreensOnLock(nav, deps.session)
    FollowSession(nav, state)
    NavHost(nav, startDestination = start) {
        onboardingGraph(nav, deps, state)
        lockGraph(nav, deps)
        unlockedGraph(nav, deps, state)
    }
}

/** After an unlock, go home; a protected route restored after process death goes to the lock screen. */
@Composable
private fun FollowSession(nav: NavHostController, state: SessionState) {
    LaunchedEffect(state) {
        val current = nav.currentDestination ?: return@LaunchedEffect
        val onLockScreens = current.hasRoute(Lock::class) || current.hasRoute(RecoveryUnlock::class)
        when {
            state == SessionState.Locked -> leaveProtectedScreens(nav)
            onLockScreens -> nav.goTo(Home)
        }
    }
}

private fun NavGraphBuilder.onboardingGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    val onboarding = deps.onboarding
    composable<Intro> { IntroScreen(onContinue = { nav.navigate(CreatePassword) }) }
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
                    nav.goTo(if (BiometricUnlock.isStrongAvailable(nav.context)) EnableBiometric else Home)
                },
            )
        }
    }
    composable<EnableBiometric> {
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            // Onboarding step 5: the password was set seconds ago, so a one-time grant replaces re-typing it.
            val grant = remember { onboarding.takeBiometricGrant() }
            EnableBiometricScreen(vm, deps.bio, grant, onboarding = true, onDone = { nav.goTo(Home) })
        }
    }
}

private fun NavGraphBuilder.lockGraph(nav: NavHostController, deps: Deps) {
    composable<Lock> {
        val vm = viewModel { LockViewModel(deps.unlock, deps.bio, deps.clock) }
        LockScreen(vm, onUseRecoveryKey = { nav.navigate(RecoveryUnlock) })
    }
    composable<RecoveryUnlock> {
        val vm = viewModel { RecoveryUnlockViewModel(deps.unlock) }
        RecoveryUnlockScreen(vm, deps.policy)
    }
}

private fun NavGraphBuilder.unlockedGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<Home> {
        Protected(state) {
            HomeScreen(
                deps.bio,
                onLock = { deps.session.lock() },
                onChangePassword = { nav.navigate(ChangePassword) },
                onEnableBio = { nav.navigate(EnableBiometricSettings) },
            )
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
private fun Protected(state: SessionState, content: @Composable () -> Unit) {
    if (state == SessionState.Unlocked) content()
}
