package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.3, 6.6: a tab keeps its state while the app is unlocked, and a lock leaves nothing of any tab, shown or
 * hidden.
 * The real Navigation library with the app's routes and lock code; the screens are stand-ins with a ViewModel each.
 */
@RunWith(AndroidJUnit4::class)
class MainTabsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class Probe(val tab: String) : ViewModel() {
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }

    private val probes = mutableListOf<Probe>()
    private lateinit var nav: NavHostController

    /** The number kept in saved state by each visit: the same one again means the state was restored. */
    private val savedNumbers = mutableMapOf<String, Int>()
    private var next = 0

    @Composable
    private fun Stand(tab: String) {
        viewModel { Probe(tab).also { probes += it } }
        savedNumbers[tab] = rememberSaveable { ++next }
        rememberSaveable { SAVED }
        Text(tab)
    }

    private fun start() {
        compose.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { App() }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun App() {
        nav = rememberNavController()
        NavHost(nav, startDestination = Home) {
            composable<Home> { Stand("DIARY") }
            composable<Calendar> { Stand("CALENDAR") }
            composable<Search> { Stand("SEARCH") }
            composable<Stats> { Stand("STATS") }
            composable<Settings> { Stand("SETTINGS") }
            composable<EntryView> { Stand("entry") }
            composable<Lock> { Text("lock") }
        }
    }

    private fun open(tab: MainTab) {
        compose.runOnUiThread { nav.openTab(tab) }
        compose.waitForIdle()
    }

    private fun routes() =
        compose.runOnUiThread { nav.screenEntries().map { it.destination.route?.substringAfterLast('.') } }

    @Test
    fun `a tab left and opened again is the same one, with its ViewModel`() {
        start()
        open(MainTab.SEARCH)
        val first = savedNumbers.getValue("SEARCH")
        open(MainTab.STATS)
        open(MainTab.SEARCH)
        assertEquals(first, savedNumbers["SEARCH"])
        assertEquals(1, probes.count { it.tab == "SEARCH" }, "a new ViewModel: the text being searched is lost")
        assertTrue(probes.none { it.cleared })
    }

    @Test
    fun `back leads to the diary from every tab`() {
        start()
        for (tab in MainTab.entries - MainTab.DIARY) {
            open(tab)
            assertEquals(2, routes().size, "the tabs pile up: ${routes()}")
            compose.runOnUiThread { nav.popBackStack() }
            compose.waitForIdle()
            assertEquals(listOf<String?>("Home"), routes())
        }
    }

    @Test
    fun `a lock clears the ViewModel and the state of all five tabs`() {
        start()
        MainTab.entries.forEach(::open)
        compose.runOnUiThread { nav.navigate(EntryView("e1")) }
        compose.waitForIdle()
        assertEquals(6, probes.size, "five tabs and the entry opened from the last one")
        val before = savedNumbers.toMap()

        compose.runOnUiThread {
            leaveProtectedScreens(nav)
            // At once, as in the background: without waiting for Compose to draw again.
            assertEquals(emptyList(), probes.filterNot { it.cleared }.map { it.tab }, "ViewModels kept after the lock")
        }
        compose.waitForIdle()
        assertEquals(listOf<String?>("Lock"), routes())

        // Unlocked again: every tab starts anew.
        compose.runOnUiThread { nav.goTo(Home) }
        compose.waitForIdle()
        MainTab.entries.forEach(::open)
        for (tab in MainTab.entries) {
            assertFalse(savedNumbers[tab.name] == before[tab.name], "${tab.name} came back as it was before the lock")
        }
    }

    @Test
    fun `a lock right after Back clears the screen that was just left too`() {
        start()
        for (leave in listOf<() -> Unit>({ nav.navigate(EntryView("e1")) }, { nav.openTab(MainTab.SEARCH) })) {
            probes.clear()
            compose.runOnUiThread { leave() }
            compose.waitForIdle()
            compose.runOnUiThread {
                // Back, and the power button before the two screens have changed places.
                nav.popBackStack()
                leaveProtectedScreens(nav)
                assertEquals(emptyList(), probes.filterNot { it.cleared }.map { it.tab }, "kept after the lock")
            }
            compose.waitForIdle()
            compose.runOnUiThread { nav.goTo(Home) }
            compose.waitForIdle()
        }
    }

    @Test
    fun `an entry and a tab tapped at once do not hide the entry from the lock`() {
        start()
        compose.runOnUiThread { nav.navigate(EntryView("e1")) }
        compose.waitForIdle()
        // The bar of the screen below can still be touched while the entry slides in.
        compose.runOnUiThread { nav.openTab(MainTab.STATS) }
        compose.waitForIdle()
        compose.runOnUiThread {
            leaveProtectedScreens(nav)
            assertEquals(emptyList(), probes.filterNot { it.cleared }.map { it.tab }, "kept after the lock")
        }
        compose.waitForIdle()
        assertFalse(SAVED in savedState(), "the state of the entry is still saved")
    }

    @Test
    fun `after a lock the saved state of the navigation holds no tab`() {
        start()
        MainTab.entries.forEach(::open)
        assertTrue(SAVED in savedState(), "the test does not see the state a hidden tab saves")
        open(MainTab.DIARY)
        compose.runOnUiThread { leaveProtectedScreens(nav) }
        compose.waitForIdle()
        assertFalse(SAVED in savedState(), "a hidden tab is still in the saved state")
    }

    /** Everything the screens and the navigation hand over to survive the process, as text. */
    private fun savedState(): String = describeSaved(compose.runOnUiThread { registry.performSave() })

    private val registry = SaveableStateRegistry(restoredValues = null) { true }

    private companion object {
        const val SAVED = "saved-by-a-tab"
    }
}
