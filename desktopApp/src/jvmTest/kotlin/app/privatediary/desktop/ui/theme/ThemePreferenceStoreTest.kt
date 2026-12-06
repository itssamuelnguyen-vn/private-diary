package app.privatediary.desktop.ui.theme

import app.privatediary.desktop.tempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** ui_settings.json (SPEC 5.5, docs/design/desktop-ui.md section 1): only the theme, anything odd means "system". */
@OptIn(ExperimentalPathApi::class)
class ThemePreferenceStoreTest {
    private val dir: Path = tempDir("pd-theme-test")
    private val file: Path = dir.resolve(ThemePreferenceStore.FILE_NAME)
    private val store = ThemePreferenceStore(file)

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `no file means follow Windows`() {
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `every mode is read back as written`() {
        for (mode in ThemeMode.entries) {
            store.write(mode)
            assertEquals(mode, ThemePreferenceStore(file).read())
        }
    }

    @Test
    fun `the file holds exactly version and theme`() {
        store.write(ThemeMode.DARK)
        val root = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals(setOf("version", "theme"), root.keys)
        assertEquals(1, root.getValue("version").jsonPrimitive.int)
        assertEquals("dark", root.getValue("theme").jsonPrimitive.content)
    }

    @Test
    fun `an unknown theme value reads as system`() {
        file.writeText("""{"version":1,"theme":"sepia"}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `a theme that is not a string reads as system`() {
        file.writeText("""{"version":1,"theme":2}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `a file with another field besides version and theme reads as system`() {
        // Review phase-5c-ui #2, first example.
        file.writeText("""{"version":1,"theme":"dark","x":"anything"}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `a version that is not the JSON integer 1 reads as system`() {
        // Review phase-5c-ui #2, second example: the string "1" was read as 1.
        for (version in listOf("\"1\"", "1.0", "1e0", "null", "true", "[1]", "{}")) {
            file.writeText("""{"version":$version,"theme":"dark"}""")
            assertEquals(ThemeMode.SYSTEM, store.read(), "version $version")
        }
    }

    @Test
    fun `a file without version or without theme reads as system`() {
        for (text in listOf("""{"theme":"dark"}""", """{"version":1}""", "{}")) {
            file.writeText(text)
            assertEquals(ThemeMode.SYSTEM, store.read(), text)
        }
    }

    @Test
    fun `a theme in another case reads as system`() {
        file.writeText("""{"version":1,"theme":"Dark"}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `the exact format still reads, whatever the spacing and key order`() {
        file.writeText("""{ "theme" : "light" ,
 "version" : 1 }""")
        assertEquals(ThemeMode.LIGHT, store.read())
    }

    @Test
    fun `another version reads as system`() {
        file.writeText("""{"version":2,"theme":"dark"}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `a damaged file reads as system`() {
        file.writeText("""{"version":1,"theme":"da""")
        assertEquals(ThemeMode.SYSTEM, store.read())
        file.writeText("[1,2]")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `an oversized file is not read`() {
        file.writeText("""{"version":1,"theme":"dark","pad":"${"x".repeat(5_000)}"}""")
        assertEquals(ThemeMode.SYSTEM, store.read())
    }

    @Test
    fun `writing leaves no temporary file`() {
        store.write(ThemeMode.LIGHT)
        val names = Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() }
        assertEquals(listOf(ThemePreferenceStore.FILE_NAME), names)
    }

    @Test
    fun `without a data directory nothing is read or written`() {
        val none = ThemePreferenceStore(null)
        none.write(ThemeMode.DARK)
        assertEquals(ThemeMode.SYSTEM, none.read())
        assertFalse(file.exists())
    }

    @Test
    fun `the controller starts from the stored choice and stores a new one`() {
        store.write(ThemeMode.LIGHT)
        val controller = ThemeController(store, SystemTheme.Fixed())
        assertEquals(ThemeMode.LIGHT, controller.mode.value)
        controller.select(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, controller.mode.value)
        assertEquals(ThemeMode.DARK, ThemePreferenceStore(file).read())
    }
}
