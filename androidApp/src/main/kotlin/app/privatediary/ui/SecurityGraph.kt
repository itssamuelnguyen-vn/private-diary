package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import app.privatediary.domain.StartRoute
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.WipeDiary
import app.privatediary.security.SessionState
import app.privatediary.ui.settings.DeleteAllScreen
import app.privatediary.ui.settings.NewRecoveryKeyScreen
import app.privatediary.ui.settings.NewRecoveryKeyViewModel
import app.privatediary.ui.settings.ReauthViewModel
import app.privatediary.ui.settings.WipeAfterFailuresScreen
import app.privatediary.ui.settings.WipingScreen

/** The first screen for what is on disk (SPEC 4.1, 6.2). */
internal fun StartupCheck.startScreen(): Any = when (route()) {
    StartRoute.LOCK -> Lock
    StartRoute.KEY_MISSING -> KeyMissing
    StartRoute.FINISH_WIPE -> Wiping
    StartRoute.ONBOARDING -> Intro
}

/** New recovery key, "delete after 20 wrong passwords", "delete all data" (SPEC 4.2, 4.15), opened from Settings. */
internal fun NavGraphBuilder.securityGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<CreateRecoveryKey> {
        Protected(state) {
            val vm = viewModel { NewRecoveryKeyViewModel(deps.newRecoveryKey) }
            NewRecoveryKeyScreen(
                vm,
                onBackup = { nav.navigate(Backup) { popUpTo<CreateRecoveryKey> { inclusive = true } } },
                onDone = { nav.popBackStack() },
            )
        }
    }
    composable<WipeAfterFailures> {
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            WipeAfterFailuresScreen(vm, deps.lockSettings, onDone = { nav.popBackStack() })
        }
    }
    composable<DeleteAll> {
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            DeleteAllScreen(vm, deps.wipe::deleteEverything, onBack = { nav.popBackStack() })
        }
    }
}

/** Public: there is no diary any more, and nothing to unlock. */
internal fun NavGraphBuilder.wipingGraph(wipe: WipeDiary) {
    composable<Wiping> {
        val state by wipe.state.collectAsState()
        WipingScreen(state, onRetry = wipe::finish)
    }
}

/**
 * Follows "delete all data": its own screen while it runs, the beginning of the app when it is done, the lock screen
 * (which says so) when it was refused. At the start of the app it goes on with what was cut short, whatever screens
 * Android restored.
 */
@Composable
internal fun FollowWipe(nav: NavHostController, wipe: WipeDiary, startup: StartupCheck, start: Any) {
    val state by wipe.state.collectAsState()
    LaunchedEffect(state) {
        when (state) {
            WipeDiary.State.Idle -> if (start == Wiping && startup.route() == StartRoute.FINISH_WIPE) wipe.finish()
            WipeDiary.State.Running, is WipeDiary.State.Unfinished ->
                if (nav.currentDestination?.hasRoute(Wiping::class) != true) nav.goTo(Wiping)
            is WipeDiary.State.Refused -> nav.goTo(Lock)
            WipeDiary.State.Finished -> {
                wipe.acknowledge()
                nav.goTo(startup.startScreen())
            }
        }
    }
}
