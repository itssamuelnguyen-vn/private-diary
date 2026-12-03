package app.privatediary.ui

import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.openSettings
import app.privatediary.security.AppLock
import app.privatediary.security.AutoLockTimer
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.theme.DiaryTheme
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 6.6, review finding 6: every lock (button, background timeout; screen off is in ScreenOffInstrumentedTest)
 * replaces the whole back stack with the lock screen, and the protected entries are DESTROYED with their ViewModels
 * cleared, also while the app is in the background (when Compose does not recompose).
 */
@RunWith(AndroidJUnit4::class)
class NavLockInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val session get() = TestApp.get<SessionManager>()

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() {
        TestApp.get<AppLock>().setTimeoutMs(AutoLockTimer.DEFAULT_TIMEOUT_MS)
        scenario?.close()
        TestApp.reset()
    }

    /** Launches the app with a NavController the test can inspect, unlocks, and opens "change password". */
    private fun unlockedOnChangePassword(): NavHostController {
        val installed = TestApp.installKeyfile()
        var nav: NavHostController? = null
        scenario = ActivityScenario.launch(MainActivity::class.java).also { s ->
            s.onActivity { activity ->
                activity.setContent {
                    DiaryTheme {
                        val controller = rememberNavController()
                        nav = controller
                        AppNavHost(controller)
                    }
                }
            }
        }
        compose.waitForTag(UiTags.LOCK_SCREEN)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(installed.password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
        compose.openSettings()
        compose.onNodeWithTag(UiTags.HOME_CHANGE_PASSWORD).performClick()
        compose.waitForTag(UiTags.CHANGE_OLD)
        return checkNotNull(nav)
    }

    private fun protectedEntries(nav: NavHostController): List<NavBackStackEntry> =
        TestApp.onMain { nav.screenEntries().filter { it.destination.isProtected() } }

    private fun assertOnlyTheLockScreenAndDestroyed(nav: NavHostController, old: List<NavBackStackEntry>) {
        assertTrue(
            TestApp.waitUntil(5_000) { protectedEntries(nav).isEmpty() },
            "a protected screen is still in the back stack after the lock",
        )
        TestApp.onMain {
            val routes = nav.screenEntries().mapNotNull { it.destination.route }
            assertEquals(1, routes.count { it.endsWith("Lock") }, "routes: $routes")
            for (entry in old) {
                assertEquals(Lifecycle.State.DESTROYED, entry.lifecycle.currentState, entry.destination.route)
                assertTrue(entry.viewModelStore.keys().isEmpty(), "ViewModels of ${entry.destination.route} kept")
            }
        }
    }

    @Test
    fun lockButtonClearsTheWholeBackStack() {
        val nav = unlockedOnChangePassword()
        val old = protectedEntries(nav)
        assertEquals(2, old.size, "Home and ChangePassword")
        TestApp.onMain { session.lock() }
        assertOnlyTheLockScreenAndDestroyed(nav, old)
    }

    @Test
    fun backgroundTimeoutClearsTheBackStackWhileStillInTheBackground() {
        val nav = unlockedOnChangePassword()
        val old = protectedEntries(nav)
        TestApp.get<AppLock>().setTimeoutMs(1_000)
        TestApp.shell("input keyevent KEYCODE_HOME")
        // ProcessLifecycleOwner reports ON_STOP ~700 ms after the last Activity stops, then 1 s timeout.
        assertTrue(TestApp.waitUntil(10_000) { session.state.value == SessionState.Locked }, "not locked in background")
        scenario?.onActivity { assertTrue(!it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        assertOnlyTheLockScreenAndDestroyed(nav, old)
    }
}
