package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Review phase-3d N1: the back arrow of a screen works once, and never takes the last screen away. */
@RunWith(AndroidJUnit4::class)
class BackTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val entries = mutableMapOf<String, NavBackStackEntry>()

    private fun start() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = Home) {
                composable<Home> { entries["home"] = it; Text("home") }
                composable<EntryView> { entries["view"] = it; Text("view") }
                composable<Editor> { entries["editor"] = it; Text("editor") }
            }
        }
        compose.waitForIdle()
    }

    private fun routes() =
        nav.screenEntries().map { it.destination.route?.substringAfterLast('.')?.substringBefore('/') }

    @Test
    fun `a double tap on back leaves one screen, not two`() {
        start()
        compose.runOnUiThread { nav.navigate(EntryView("e1")) }
        compose.waitForIdle()
        compose.runOnUiThread {
            repeat(2) { nav.back(entries.getValue("view")) }
            assertEquals(listOf<String?>("Home"), routes())
            nav.back(entries.getValue("home"))
            assertEquals(listOf<String?>("Home"), routes(), "the app has no screen left")
        }
    }

    @Test
    fun `a screen that is done late does not close the one after it`() {
        start()
        compose.runOnUiThread { nav.navigate(EntryView("e1")) }
        compose.waitForIdle()
        compose.runOnUiThread { nav.navigate(Editor("e1")) }
        compose.waitForIdle()
        compose.runOnUiThread {
            nav.back(entries.getValue("editor"))
            nav.back(entries.getValue("editor")) // its save ended only now
            assertEquals(2, nav.screenEntries().size, "${routes()}")
        }
    }

    @Test
    fun `every screen goes back through it`() {
        val raw = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().filter { "popBackStack(" in it }.map { "${f.name}: ${it.trim()}" } }.toList()
        assertEquals(1, raw.size, raw.joinToString("\n"))
        assertTrue(raw.single().startsWith("MainTabs.kt"))
    }
}
