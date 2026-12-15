package app.privatediary.desktop.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SPEC 9.2: every secret input of the desktop app goes through `PasswordInput` (ui/PasswordFields.kt), which hides
 * the text from accessibility, blocks undo and gives no copy or cut. Anything that looks like a secret input
 * elsewhere fails: a secure field, a password keyboard, a password transformation or obfuscation, or the
 * `password()` semantics. Plain file scan of every main source set: no Skia needed.
 */
class SecureFieldsOnlyThroughWrapperTest {
    private val src = File("src")
    private val wrapper = "desktop/ui/PasswordFields.kt"
    private val secretInput = Regex(
        """\b(?:Basic|Outlined)?SecureTextField\b|KeyboardType\.(?:Password|NumberPassword)\b|""" +
            """PasswordVisualTransformation|TextObfuscationMode|\bpassword\(\)""",
    )

    @Test
    fun `secret inputs appear only in PasswordFields`() {
        val files = src.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.endsWith("Main") }
            .flatMap { set -> File(set, "kotlin").walkTopDown().filter { it.extension == "kt" }.toList() }
        assertTrue(files.any { it.invariantSeparatorsPath.endsWith(wrapper) }, "the scan did not find $wrapper")
        val outside = files.filterNot { it.invariantSeparatorsPath.endsWith(wrapper) }
            .filter { file -> file.readLines().any { secretInput.containsMatchIn(it) } }
            .map { it.relativeTo(src).invariantSeparatorsPath }
        assertEquals(emptyList(), outside, "use PasswordInput")
    }
}
