package app.privatediary.security

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SPEC 9.1 (T3, T4): every secret input of the Android app goes through `PasswordField` or `RecoveryKeyField`
 * (ui/components/Inputs.kt), which hide the text from accessibility and autofill, turn off keyboard learning and
 * suggestions, and give no copy or cut. Anything that looks like a secret input elsewhere fails: a secure field, a
 * password keyboard, a password transformation or obfuscation, or the `password()` semantics. Every Kotlin source set
 * of the module is scanned (main, flavors, build types).
 */
class SecureFieldsOnlyThroughWrappersTest {
    private val src = File("src")
    private val wrappers = "ui/components/Inputs.kt"
    private val secretInput = Regex(
        """\b(?:Basic|Outlined)?SecureTextField\b|KeyboardType\.(?:Password|NumberPassword)\b|""" +
            """PasswordVisualTransformation|TextObfuscationMode|\bpassword\(\)""",
    )

    private fun productionSources(): List<File> = src.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
        .flatMap { set -> File(set, "kotlin").walkTopDown().filter { it.extension == "kt" }.toList() }

    @Test
    fun `secret inputs appear only inside the two wrappers`() {
        val files = productionSources()
        assertTrue(files.any { it.invariantSeparatorsPath.endsWith(wrappers) }, "the scan did not find $wrappers")
        val outside = files.filterNot { it.invariantSeparatorsPath.endsWith(wrappers) }
            .filter { file -> file.readLines().any { secretInput.containsMatchIn(it) } }
            .map { it.relativeTo(src).invariantSeparatorsPath }
        assertEquals(emptyList(), outside, "use PasswordField or RecoveryKeyField")
    }

    /** The two others take a fixed word (XOÁ, THAY THẾ), never a secret or diary text: one field each. */
    @Test
    fun `text inputs appear only inside the wrappers`() {
        val input = Regex("""\b(?:Basic|Outlined)?TextField\(|\bTextField as\b|\bEditText\b|\bAndroidView\(""")
        val outside = productionSources().filterNot { it.invariantSeparatorsPath.endsWith(wrappers) }
            .associate { it.name to input.findAll(it.readText()).count() }.filterValues { it > 0 }
        assertEquals(mapOf("KeyMissingScreen.kt" to 1, "RestoreScreen.kt" to 1), outside, "use ContentTextField")
    }

    @Test
    fun `inside the wrappers file no field has a value for autofill`() {
        val text = File(src, "main/kotlin/app/privatediary/$wrappers").readText()
        val fields = Regex("""\b(?:Basic|Outlined)?(?:Secure)?TextField\(\n""").findAll(text).count()
        val guarded = Regex("""secretForAccessibility\(state\)|semantics \{ noValueForAutofill\(\) \}""")
        assertEquals(4, fields)
        assertEquals(fields, guarded.findAll(text).count(), "every field needs noValueForAutofill")
    }

    @Test
    fun `inside the wrappers file each secure field is hidden from accessibility`() {
        val text = File(src, "main/kotlin/app/privatediary/$wrappers").readText()
        val fields = Regex("""\b(?:Basic|Outlined)?SecureTextField\(""").findAll(text).count()
        val masked = Regex("""secretForAccessibility\(state\)""").findAll(text).count()
        assertEquals(2, fields)
        assertEquals(fields, masked, "every secure field needs secretForAccessibility")
    }
}
