package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.IncomingPackage
import app.privatediary.security.SessionManager
import kotlin.reflect.KClass
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 5.4 (phase 3f-2): where a package from another app leads, with the app open, locked, or not set up yet. */
@RunWith(AndroidJUnit4::class)
class FollowIncomingPackageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val session = SessionManager()
    private val incoming = IncomingPackage(session)
    private val uri = "content://other.app/1"
    private val settled = MutableStateFlow(true)
    private lateinit var nav: NavHostController

    // TEST FIXTURE ONLY — not a real secret
    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    private fun start(at: Any) {
        compose.setContent {
            nav = rememberNavController()
            FollowIncomingPackage(nav, incoming, session, settled)
            NavHost(nav, startDestination = at) {
                composable<Lock> { Text("lock") }
                composable<Home> { Text("home") }
                composable<EntryView> { Text("entry") }
                composable<RestoreBackup> { Text("restore") }
                composable<ImportTransferPackage> { Text("import") }
            }
        }
        compose.waitForIdle()
    }

    private fun assertAt(route: KClass<*>) = compose.runOnIdle {
        assertTrue(nav.currentDestination!!.hasRoute(route), "at ${nav.currentDestination?.route}")
    }

    private fun importScreens() =
        nav.screenEntries().count { it.destination.hasRoute(ImportTransferPackage::class) }

    @Test
    fun withTheDiaryOpenTheImportScreenOpensOnTopOfWhatIsThere() {
        unlock()
        start(Home)
        compose.runOnIdle { nav.navigate(EntryView("e1")) }
        compose.runOnIdle { incoming.offer(uri) }
        assertAt(ImportTransferPackage::class)
        compose.runOnIdle {
            assertEquals(1, importScreens())
            incoming.take() // as the import screen does
            nav.popBackStack()
        }
        assertAt(EntryView::class)
    }

    @Test
    fun whileLockedItWaitsForTheUnlock() {
        start(Lock)
        compose.runOnIdle { incoming.offer(uri) }
        assertAt(Lock::class)
        unlock()
        assertAt(Lock::class) // the diary comes first: FollowSession leads there
        compose.runOnIdle { nav.goTo(Home) }
        assertAt(ImportTransferPackage::class)
        assertEquals(uri, incoming.take())
    }

    @Test
    fun textTheLockCouldNotSaveComesBackFirst() {
        unlock()
        settled.value = false
        start(Home)
        compose.runOnIdle { incoming.offer(uri) }
        assertAt(Home::class)
        compose.runOnIdle {
            nav.navigate(EntryView("unsaved")) // the editor of that text, in the app
            settled.value = true
        }
        assertAt(ImportTransferPackage::class)
        compose.runOnIdle { assertEquals(1, importScreens()) }
    }

    @Test
    fun lockedAgainBeforeThePasswordItIsDropped() {
        start(Lock)
        compose.runOnIdle { incoming.offer(uri) }
        compose.runOnIdle { session.lock() }
        unlock()
        compose.runOnIdle { nav.goTo(Home) }
        assertAt(Home::class)
        assertNull(incoming.take())
    }

    @Test
    fun theLockOnComingBackDoesNotDropIt() {
        unlock()
        start(Home)
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        incoming.offer(uri) // the other app is in front
        session.lock() // AppLock: the auto-lock time had passed
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnIdle { nav.goTo(Lock) }
        unlock()
        compose.runOnIdle { nav.goTo(Home) }
        assertAt(ImportTransferPackage::class)
    }

    @Test
    fun aRestoreThatBelongsToTheSetupIsFinishedFirst() {
        unlock()
        start(RestoreBackup(afterSetup = true))
        compose.runOnIdle { incoming.offer(uri) }
        assertAt(RestoreBackup::class)
        compose.runOnIdle { nav.goTo(Home) }
        assertAt(ImportTransferPackage::class)
    }
}
