package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.FakeDatabaseFile
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.OutsideData
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.WipeDiary
import app.privatediary.domain.WipeMarker
import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.SessionManager
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.reflect.KClass
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.1, 4.15 (review phase-3e-1 #1): which screen the app shows during and after "delete all data", with the real
 * Navigation, also when Android killed the app and restores the screens it had.
 */
@RunWith(AndroidJUnit4::class)
class FollowWipeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = Files.createTempDirectory("wipe-ui").toFile()
    private val keyfiles = FakeKeyfiles()
    private val database = FakeDatabaseFile().apply { present = true }
    private val marker = WipeMarker(dir)
    private val startup = StartupCheck(keyfiles, database, File(dir, "att"), FakeBiometricKeys(), marker)
    private var clearError: Exception? = null
    private val outside = object : OutsideData {
        override fun dropCache() = Unit
        override suspend fun stopWork() = Unit
        override suspend fun clear() {
            clearError?.let { throw it }
        }
    }
    private lateinit var nav: NavHostController
    private var wipe = process()

    /** The app's object in a new process. */
    private fun process() = WipeDiary(
        SessionManager(), keyfiles, startup, AutosaveRegistry(), marker, outside,
        CoroutineScope(Dispatchers.Unconfined),
    )

    private fun start(): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            nav = rememberNavController()
            val start = startup.startScreen()
            FollowWipe(nav, wipe, startup)
            NavHost(nav, startDestination = start) {
                composable<Intro> { Text("intro") }
                composable<Lock> { Text("lock") }
                composable<RecoveryUnlock> { Text("recovery") }
                composable<KeyMissing> { Text("missing") }
                composable<Wiping> { Text("wiping") }
                composable<CreatePassword> { Text("password") }
            }
        }
        compose.waitForIdle()
        return restoration
    }

    private fun assertAt(route: KClass<*>, message: String = "") = compose.runOnIdle {
        assertTrue(nav.currentDestination!!.hasRoute(route), "$message: at ${nav.currentDestination?.route}")
    }

    private fun gone() {
        keyfiles.keyfile = null
        database.present = false
    }

    @Test
    fun `a wipe that ended in the background of a killed app starts at the beginning`() {
        val restoration = start()
        assertAt(Lock::class)
        gone()
        wipe = process()
        restoration.emulateSavedInstanceStateRestore()
        assertAt(Intro::class, "restored on the lock screen")
    }

    @Test
    fun `restored on the wiping screen with nothing left to delete, it starts at the beginning`() {
        val restoration = start()
        compose.runOnIdle { nav.goTo(Wiping) }
        gone()
        wipe = process()
        restoration.emulateSavedInstanceStateRestore()
        assertAt(Intro::class)
    }

    @Test
    fun `restored on the lock screen, a wipe that was cut short goes on`() {
        val restoration = start()
        keyfiles.keyfile = null
        marker.set()
        wipe = process()
        restoration.emulateSavedInstanceStateRestore()
        assertAt(Intro::class)
        assertTrue(!database.present && !marker.exists())
    }

    @Test
    fun `restored on the wiping screen although the diary is still there, it is the lock screen`() {
        val restoration = start()
        compose.runOnIdle { nav.goTo(Wiping) }
        wipe = process()
        restoration.emulateSavedInstanceStateRestore()
        assertAt(Lock::class)
    }

    @Test
    fun `the lock screen and the setup are left alone when they fit`() {
        start()
        assertAt(Lock::class)
        compose.runOnIdle { nav.navigate(RecoveryUnlock) }
        assertAt(RecoveryUnlock::class)
    }

    @Test
    fun `an unfinished wipe stays on its screen, a finished one leads to the beginning`() {
        start()
        clearError = IOException("test")
        compose.runOnIdle { wipe.deleteEverything(Reauthenticated()) }
        assertAt(Wiping::class)
        clearError = null
        compose.runOnIdle { wipe.finish() }
        assertAt(Intro::class)
    }

    @Test
    fun `a refused wipe shows the lock screen`() {
        start()
        keyfiles.deleteError = IOException("test")
        compose.runOnIdle { wipe.deleteEverything(Reauthenticated()) }
        assertAt(Lock::class)
        assertTrue(database.present)
    }
}
