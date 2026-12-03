package app.privatediary.security

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.ui.AppNavHost
import app.privatediary.ui.isProtected
import app.privatediary.ui.screenEntries
import app.privatediary.ui.theme.DiaryTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 6.6: turning the screen off locks at once and wipes the DEK.
 *
 * Run this class LAST and on its own: on a phone with a secure lock screen the real screen-off locks the phone, and
 * later tests could not bring an Activity to the foreground until someone unlocks it.
 */
@RunWith(AndroidJUnit4::class)
class ScreenOffInstrumentedTest {
    private val session get() = TestApp.get<SessionManager>()

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return condition()
    }

    @Test
    fun screenOffLocksAtOnceAndWipesTheDek() {
        TestApp.reset()
        ActivityScenario.launch(MainActivity::class.java).use {
            val dek = TestApp.installKeyfile().dek
            session.open(dek, session.lockGeneration())
            try {
                shell("input keyevent KEYCODE_SLEEP")
                assertTrue(waitUntil(5_000) { session.state.value == SessionState.Locked }, "not locked on screen off")
                assertTrue(session.awaitCleanup(5_000))
                assertTrue(dek.all { it == 0.toByte() })
            } finally {
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
            }
        }
        TestApp.reset()
    }

    @Test
    fun screenOffReplacesTheBackStackWithTheLockScreen() {
        // Review finding 6: while the screen is off Compose does not recompose; the lock listener still navigates.
        TestApp.reset()
        val installed = TestApp.installKeyfile()
        var nav: NavHostController? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    DiaryTheme {
                        val controller = rememberNavController()
                        nav = controller
                        AppNavHost(controller)
                    }
                }
            }
            TestApp.waitUntil(5_000) { nav != null }
            val dek = installed.dek
            TestApp.onMain { session.open(dek, session.lockGeneration()) }
            assertTrue(TestApp.waitUntil(10_000) {
                TestApp.onMain { checkNotNull(nav).screenEntries().any { it.destination.isProtected() } }
            }, "Home was not shown")
            val old = TestApp.onMain {
                checkNotNull(nav).screenEntries().filter { it.destination.isProtected() }
            }
            try {
                shell("input keyevent KEYCODE_SLEEP")
                assertTrue(waitUntil(5_000) { session.state.value == SessionState.Locked }, "not locked on screen off")
                assertTrue(TestApp.waitUntil(5_000) {
                    TestApp.onMain { checkNotNull(nav).screenEntries().none { it.destination.isProtected() } }
                }, "a protected screen is still in the back stack")
                TestApp.onMain {
                    old.forEach { assertEquals(Lifecycle.State.DESTROYED, it.lifecycle.currentState) }
                }
            } finally {
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
            }
        }
        TestApp.reset()
    }
}
