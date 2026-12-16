package app.privatediary.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.BuildConfig
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.15 "About": what is said about the app, and a licence for every library it ships. */
@RunWith(AndroidJUnit4::class)
class LicensesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val library = Regex("""^([\w-]+)\s*=\s*\{\s*module\s*=\s*"([^":]+):""")
    private val shipped = Regex("""^\s*(?:\w+Implementation|implementation|api)\(.*\blibs\.([A-Za-z0-9.]+)""")

    /** Catalog accessor (as the build files write it) to Maven group. */
    private fun catalog(): Map<String, String> = File("../gradle/libs.versions.toml").readLines()
        .mapNotNull { library.find(it)?.destructured }
        .associate { (alias, group) -> alias.replace('-', '.').replace('_', '.') to group }

    private fun shippedGroups(): Set<String> {
        val groups = catalog()
        return listOf("build.gradle.kts", "../shared/build.gradle.kts").flatMap { File(it).readLines() }
            .filterNot { it.trim().startsWith("testImpl") || it.trim().startsWith("androidTestImpl") }
            .filterNot { it.trim().startsWith("debugImpl") }
            .mapNotNull { shipped.find(it)?.groupValues?.get(1)?.removeSuffix(".get") }
            .map { checkNotNull(groups[it]) { "not in the catalog: $it" } }
            .toSet()
    }

    @Test
    fun everyLibraryOfTheAppIsListed() {
        val groups = shippedGroups()
        // Guards against a vacuous pass when the build files are written another way.
        for (known in listOf("net.zetetic", "com.goterl", "net.java.dev.jna", "com.mikepenz", "androidx.room")) {
            assertTrue(known in groups, "$known was not found in the build files")
        }
        val listed = OPEN_SOURCE.flatMap { it.groups }
        val missing = groups.filterNot { g -> listed.any { g == it || g.startsWith("$it.") } }
        assertEquals(emptyList(), missing, "add them to OpenSource.kt, with their licence")
    }

    @Test
    fun everyLicenceCanBeRead() {
        for (item in OPEN_SOURCE) {
            val text = compose.activity.resources.openRawResource(item.text).use { it.readBytes().decodeToString() }
            assertTrue(text.length > MIN_TEXT && "�" !in text, item.name)
        }
    }

    @Test
    fun aTapOpensAndClosesALicence() {
        compose.setContent { Themed { LicensesScreen(onBack = {}) } }
        val row = compose.onNodeWithTag(UiTags.LICENSE_PREFIX + "libsodium")
        row.performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.LICENSE_TEXT).assertExists()
        compose.onNodeWithText("Frank Denis", substring = true).assertExists()
        row.performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.LICENSE_TEXT).assertDoesNotExist()
    }

    @Test
    fun aboutNamesTheVersionAndLeadsToTheLicences() {
        var opened = 0
        compose.setContent { Themed { AboutScreen(onLicenses = { opened++ }, onBack = {}) } }
        compose.onNodeWithText(BuildConfig.VERSION_NAME, substring = true).assertExists()
        compose.onNodeWithTag(UiTags.ABOUT_LICENSES).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    private companion object {
        const val MIN_TEXT = 300
    }
}
