package app.privatediary.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import app.privatediary.ui.theme.Diary

/** From this width the tabs are a rail on the left instead of a bar at the bottom. */
private const val RAIL_WIDTH_DP = 600

/**
 * A top-level screen with the tabs (docs/design/android-ui.md section 5.3): a bar at the bottom, or a rail on the left
 * from [RAIL_WIDTH_DP]. The bar makes room for the keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TabFrame(current: MainTab, onTab: (MainTab) -> Unit, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= RAIL_WIDTH_DP.dp) {
            Row(Modifier.fillMaxSize()) {
                Rail(current, onTab)
                // Only the side the rail covers: the content still keeps clear of the status and navigation bars.
                val covered = NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                Box(Modifier.weight(1f).consumeWindowInsets(covered)) { content() }
            }
        } else {
            val showBar = !WindowInsets.isImeVisible
            Column(Modifier.fillMaxSize()) {
                val covered = NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
                val inside = if (showBar) Modifier.consumeWindowInsets(covered) else Modifier
                Box(Modifier.weight(1f).then(inside)) { content() }
                if (showBar) Bar(current, onTab)
            }
        }
    }
}

@Composable
private fun Bar(current: MainTab, onTab: (MainTab) -> Unit) {
    NavigationBar(Modifier.testTag(UiTags.TABS), containerColor = Diary.colors.side) {
        MainTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { if (tab != current) onTab(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { TabLabel(tab) },
                modifier = Modifier.testTag(tab.tag),
            )
        }
    }
}

@Composable
private fun Rail(current: MainTab, onTab: (MainTab) -> Unit) {
    NavigationRail(Modifier.testTag(UiTags.TABS), containerColor = Diary.colors.side) {
        MainTab.entries.forEach { tab ->
            NavigationRailItem(
                selected = tab == current,
                onClick = { if (tab != current) onTab(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { TabLabel(tab) },
                modifier = Modifier.testTag(tab.tag),
            )
        }
    }
}

/** One line at any font size. */
@Composable
private fun TabLabel(tab: MainTab) {
    val full = stringResource(tab.fullLabel)
    Text(
        stringResource(tab.label),
        Modifier.semantics { contentDescription = full },
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Switches to [tab]. The diary is always at the bottom, so Back leads to it from every other tab; the tab that is left
 * keeps its state and its ViewModel (scroll position, the text being searched) until it is opened again or the app
 * locks ([restoreHiddenTabs]).
 *
 * Only from a tab: the bar can still be touched while an entry opened from it slides in, and the entry would then be
 * kept out of sight with the tab, where the lock does not find it (review phase-3e-1 #6).
 */
internal fun NavHostController.openTab(tab: MainTab) {
    if (MainTab.entries.none { currentDestination?.hasRoute(it.route::class) == true }) return
    navigate(tab.route) {
        popUpTo<Home> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Leaves the screen of [from]: once, however often it is asked, and only while it is the current one. A screen on its
 * way out can still be touched, and can finish something late; a second pop would then take the next screen too, or the
 * last one, which leaves the app empty (review phase-3d N1).
 */
internal fun NavHostController.back(from: NavBackStackEntry) {
    if (currentBackStackEntry?.id == from.id && previousBackStackEntry != null) popBackStack()
}

/**
 * Puts the tabs that [openTab] keeps out of sight back on the back stack, for a lock to pop them with the rest (SPEC
 * 6.6). The NavController holds them, with their ViewModels, outside the back stack, where popping it does not reach.
 * Its own `clearBackStack` is not enough: it lets go of the ViewModels only when Compose draws again, which does not
 * happen while the app is in the background.
 */
internal fun NavHostController.restoreHiddenTabs() {
    for (tab in MainTab.entries) {
        if (screenEntries().none { it.destination.hasRoute(tab.route::class) }) {
            navigate(tab.route) { restoreState = true }
        }
    }
}
