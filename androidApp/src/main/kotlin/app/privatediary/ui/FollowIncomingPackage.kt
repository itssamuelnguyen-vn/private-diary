package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import app.privatediary.domain.IncomingPackage
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.transfer.ImportPackageViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Opens the import screen for a package another app handed over (SPEC 5.4, phase 3f-2): at once when the diary is open,
 * or right after the unlock. On top of what is open, so Back leads there again. Not before the diary itself is there
 * (a setup, or a restore that belongs to it, is finished first), not before the unlock has [settled] (text the lock
 * could not save may open the editor, which must not land on top of a password field), and only while the app is in
 * front.
 */
@Composable
internal fun FollowIncomingPackage(
    nav: NavHostController,
    incoming: IncomingPackage,
    session: SessionManager,
    settled: StateFlow<Boolean>,
) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(nav, incoming, settled, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch { incoming.waiting.collect { if (it) incoming.arrived() } }
            val unlocked = combine(session.state, settled) { state, ready -> ready && state == SessionState.Unlocked }
            combine(incoming.waiting, unlocked, nav.currentBackStackEntryFlow) { waiting, open, _ ->
                waiting && open
            }.collect { wanted ->
                if (wanted && nav.hasDiary() && !nav.isImporting()) nav.navigate(ImportTransferPackage)
            }
        }
    }
}

private fun NavHostController.hasDiary() = screenEntries().any { it.destination.hasRoute(Home::class) }

/** Asked of the controller itself: the flow can still tell about the screen before. */
private fun NavHostController.isImporting() = currentDestination?.hasRoute(ImportTransferPackage::class) == true

/** The import screen takes what is waiting, also when it was open already. */
@Composable
internal fun TakeIncomingPackage(incoming: IncomingPackage, vm: ImportPackageViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(incoming, vm, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            incoming.waiting.collect { waiting -> if (waiting) incoming.take()?.let(vm::received) }
        }
    }
}
