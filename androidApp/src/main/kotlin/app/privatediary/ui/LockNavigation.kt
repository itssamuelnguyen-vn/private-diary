package app.privatediary.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionManager
import app.privatediary.ui.editor.EntryAutosave
import app.privatediary.ui.templates.TemplateAutosave
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Destinations usable without an open session. Every other destination is protected (review finding 6: fail
 * closed, so a screen added later is protected without anyone remembering to list it).
 */
private fun NavDestination.isPublic() =
    hasRoute(Intro::class) || hasRoute(CreatePassword::class) || hasRoute(ShowRecoveryKey::class) ||
        hasRoute(ConfirmRecoveryKey::class) || hasRoute(Lock::class) || hasRoute(RecoveryUnlock::class) ||
        hasRoute(KeyMissing::class) || hasRoute(Wiping::class)

internal fun NavDestination.isProtected() = this !is NavGraph && !isPublic()

internal fun NavHostController.goTo(route: Any) = navigate(route) { popUpTo(graph.id) { inclusive = true } }

/**
 * SPEC 6.6 "when locking: clear the back stack, back to the lock screen" (review finding 6), run from the
 * [SessionManager] lock listener, NOT from composition: Compose pauses recomposition while the Activity is stopped,
 * so a lock in the background (timeout, screen off) would otherwise do nothing until the app returns.
 */
@Composable
internal fun LeaveProtectedScreensOnLock(nav: NavHostController, session: SessionManager) {
    DisposableEffect(nav, session) {
        val main = Handler(Looper.getMainLooper())
        val leave = Runnable { leaveProtectedScreens(nav) }
        val listener: () -> Unit = {
            if (Looper.myLooper() == Looper.getMainLooper()) leave.run() else main.post(leave)
        }
        session.addLockListener(listener)
        onDispose {
            session.removeLockListener(listener)
            main.removeCallbacks(leave)
        }
    }
}

/**
 * If any entry of the back stack (not only the current one) is protected, or still on the screen because Back has just
 * left it, replace the whole stack with [Lock] and
 * finish the pop at once: the popped entries are DESTROYED and their ViewModels cleared now, even in the background.
 * Their composables are disposed when composition resumes, before the first frame is drawn, and [Protected] draws
 * nothing while locked. The tabs out of sight are brought back first, so they go the same way.
 */
internal fun leaveProtectedScreens(nav: NavHostController) {
    // Off the back stack already, but with its ViewModel until the screens have changed places (review phase-3e-1 #6).
    val leaving = nav.visibleEntries.value
    if ((nav.screenEntries() + leaving).none { it.destination.isProtected() }) return
    nav.restoreHiddenTabs()
    val before = (nav.screenEntries() + leaving).distinctBy { it.id }
    nav.goTo(Lock)
    val after = nav.screenEntries().map { it.id }.toSet()
    val composeNavigator = nav.navigatorProvider.getNavigator(ComposeNavigator::class.java)
    before.filter { it.id !in after }.forEach(composeNavigator::onTransitionComplete)
}

/**
 * Right after an unlock: saves what the last lock could not (SPEC 4.4). What still cannot be saved is shown in the
 * editor, which says so; nothing happens when nothing was left.
 */
internal suspend fun resumeUnsavedText(
    nav: NavHostController,
    autosave: AutosaveRegistry,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    if (autosave.waiting.isEmpty()) return
    withContext(io) { autosave.flushAll() }
    val route: Any = autosave.waiting.firstNotNullOfOrNull { left ->
        when (left) {
            is EntryAutosave -> Editor(id = left.entryId, unsaved = true)
            is TemplateAutosave -> TemplateEdit(id = left.templateId, unsaved = true)
            else -> null
        }
    } ?: return
    nav.navigate(route)
}

/** The back stack of screens (every destination of this app is a composable), through public API. */
internal fun NavHostController.screenEntries(): List<NavBackStackEntry> =
    navigatorProvider.getNavigator(ComposeNavigator::class.java).backStack.value
