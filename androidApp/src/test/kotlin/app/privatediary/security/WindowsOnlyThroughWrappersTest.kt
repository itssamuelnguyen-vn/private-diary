package app.privatediary.security

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SPEC 9.1 (T2): a dialog, a menu, a sheet or a tooltip is a window of its own, where the FLAG_SECURE of the Activity
 * does not apply. They are opened only through the wrappers of security/SecureUi.kt. detekt bans the imports
 * (config/detekt/detekt.yml); this scan also finds an import under another name and a call by its full name, which
 * detekt does not see, in every Kotlin source set of the module.
 */
class WindowsOnlyThroughWrappersTest {
    private val src = File("src")
    private val wrappers = "security/SecureUi.kt"
    private val names = "ModalBottomSheet|AlertDialog|BasicAlertDialog|DatePickerDialog|TimePickerDialog|Dialog|" +
        "Popup|DropdownMenu|ExposedDropdownMenu|TooltipBox|ExpandedFullScreenSearchBar|ExpandedDockedSearchBar"

    /** A call (`ModalBottomSheet(`, also after a package name) or an import of one, whatever it is called after. */
    private val rawWindow = Regex(
        """(?<![A-Za-z0-9_])(?:$names)\s*\(|""" + """^import\s+androidx\.compose\.\S*\.(?:$names)\b""",
    )

    private fun sources(): List<File> = src.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
        .flatMap { set -> File(set, "kotlin").walkTopDown().filter { it.extension == "kt" }.toList() }

    private fun opensWindow(line: String): Boolean {
        val code = line.trim()
        return !code.startsWith("*") && !code.startsWith("/") && rawWindow.containsMatchIn(code)
    }

    @Test
    fun `windows are opened only by the secure wrappers`() {
        val files = sources()
        assertTrue(files.any { it.invariantSeparatorsPath.endsWith(wrappers) }, "the scan did not find $wrappers")
        val outside = files.filterNot { it.invariantSeparatorsPath.endsWith(wrappers) }
            .filter { file -> file.readLines().any(::opensWindow) }
            .map { it.relativeTo(src).invariantSeparatorsPath }
        assertEquals(emptyList(), outside, "use the wrappers of $wrappers")
    }

    @Test
    fun `the scan sees every way to a raw sheet`() {
        for (line in listOf(
            "    ModalBottomSheet(onDismissRequest = {}) {",
            "androidx.compose.material3.ModalBottomSheet({}) {}",
            "import androidx.compose.material3.ModalBottomSheet",
            "import androidx.compose.material3.ModalBottomSheet as Sheet",
            "import androidx.compose.ui.window.Popup",
        )) assertTrue(opensWindow(line), line)
        for (line in listOf(
            "SecureBottomSheet(onClose) {",
            " * ModalBottomSheet(...) is a window",
            "DateRangePicker(state)",
        )) assertFalse(opensWindow(line), line)
    }

    @Test
    fun `every window of the wrappers asks for the secure policy`() {
        val text = File(src, "main/kotlin/app/privatediary/$wrappers").readText()
        val windows = text.lines().count { opensWindow(it) && !it.startsWith("import") }
        val secured = Regex("""secureDialogProperties\(\),|securePolicy = dialogSecurePolicy\(""").findAll(text).count()
        assertEquals(5, windows, "alert, date picker, time picker, menu, sheet")
        // One of them is in secureDialogProperties itself, which the alert and the two pickers use.
        assertEquals(windows + 1, secured)
    }
}
