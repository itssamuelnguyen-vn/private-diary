package app.privatediary.desktop.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * SPEC 9.1, 9.2: every secure text field of the desktop app goes through `PasswordInput` (ui/PasswordFields.kt),
 * which hides the text from accessibility, blocks undo and gives no copy or cut. Plain file scan: no Skia needed.
 */
class SecureFieldsOnlyThroughWrapperTest {
    private val root = File("src/jvmMain/kotlin/app/privatediary/desktop")
    private val secureField = Regex("""\b(?:Basic|Outlined)?SecureTextField\b""")

    @Test
    fun `secure text fields appear only in PasswordFields`() {
        val outside = root.walkTopDown().filter { it.extension == "kt" }
            .filter { !it.invariantSeparatorsPath.endsWith("ui/PasswordFields.kt") }
            .filter { file -> file.readLines().any { secureField.containsMatchIn(it) } }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toList()
        assertEquals(emptyList(), outside, "use PasswordInput")
    }
}
