package app.privatediary.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import app.privatediary.R
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.domain.StartRoute
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.WipeDiary
import app.privatediary.security.SecureAlertDialog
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
    composable<CreateRecoveryKey> { entry ->
        Protected(state) {
            val vm = viewModel { NewRecoveryKeyViewModel(deps.newRecoveryKey) }
            NewRecoveryKeyScreen(
                vm,
                onBackup = { nav.navigate(Backup) { popUpTo<CreateRecoveryKey> { inclusive = true } } },
                onDone = { nav.back(entry) },
            )
        }
    }
    composable<WipeAfterFailures> { entry ->
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            WipeAfterFailuresScreen(vm, deps.lockSettings, onDone = { nav.back(entry) })
        }
    }
    composable<DeleteAll> { entry ->
        Protected(state) {
            val vm = viewModel { ReauthViewModel(deps.unlock) }
            DeleteAllScreen(vm, deps.wipe::deleteEverything, onBack = { nav.back(entry) })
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
 * (which says so) when it was refused.
 *
 * While nothing runs it corrects the screens Android restored after it killed the app (review phase-3e-1 #1): they win
 * over the first screen, so a wipe that ended in the background would leave the user on "deleting", or on a lock screen
 * for a diary that is gone. A wipe that was cut short goes on.
 */
@Composable
internal fun FollowWipe(nav: NavHostController, wipe: WipeDiary, startup: StartupCheck, onFinished: () -> Unit = {}) {
    val state by wipe.state.collectAsState()
    LaunchedEffect(state) {
        when (state) {
            WipeDiary.State.Idle ->
                if (startup.route() == StartRoute.FINISH_WIPE) wipe.finish() else nav.leaveStaleScreen(startup)
            // The lock is clearing the screens: it leads to the lock screen first.
            WipeDiary.State.Starting -> Unit
            WipeDiary.State.Running, is WipeDiary.State.Unfinished -> if (!nav.isAt<Wiping>()) nav.goTo(Wiping)
            // Unless a lock screen made meanwhile has told it already: it is then the right one.
            is WipeDiary.State.Refused -> if (wipe.state.value == state) nav.goTo(Lock)
            WipeDiary.State.Finished -> {
                onFinished()
                wipe.acknowledge()
                nav.goTo(startup.startScreen())
            }
        }
    }
}

private inline fun <reified T : Any> NavHostController.isAt() = currentDestination?.hasRoute(T::class) == true

/** On a screen for a locked diary, or for a wipe, that no longer fits what is on disk: to the one that does. */
private fun NavHostController.leaveStaleScreen(startup: StartupCheck) {
    val screen = startup.startScreen()
    val stale = if (screen == Lock) isAt<Wiping>() else isAt<Wiping>() || isAt<Lock>() || isAt<RecoveryUnlock>()
    if (stale) goTo(screen)
}

/** Once, after the unlock or on leaving the screen: the new recovery key that was shown never came into use. */
@Composable
internal fun DroppedKeyNotice(newKey: NewRecoveryKey, state: SessionState) {
    val dropped by newKey.dropped.collectAsState()
    if (!dropped || state != SessionState.Unlocked) return
    SecureAlertDialog(
        onDismissRequest = newKey::forgetDropped,
        confirmButton = {
            TextButton(newKey::forgetDropped, Modifier.testTag(UiTags.DIALOG_CONFIRM)) {
                Text(stringResource(R.string.action_understood))
            }
        },
        title = { Text(stringResource(R.string.new_key_dropped_title)) },
        text = { Text(stringResource(R.string.new_key_dropped)) },
    )
}
