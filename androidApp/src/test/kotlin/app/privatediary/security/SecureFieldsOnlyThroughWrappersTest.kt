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

    /**
     * Review 7e-A P1 (SPEC 6.6): every secret field takes its state from `rememberSecretFieldState` (kept through a
     * configuration change, wiped when the app leaves, never saved). A plain `remember { TextFieldState() }` is left
     * only for the fixed words (XOÁ, THAY THẾ), the tag input of the editor and a tag's new name; nothing in the
     * module keeps a text field in saveable state.
     */
    @Test
    fun `secret fields take their state from rememberSecretFieldState`() {
        val plain = Regex("""remember \{ TextFieldState\(\)""")
        val found = productionSources()
            .associate { file -> file.name to code(file).count { plain.containsMatchIn(it) } }
            .filterValues { it > 0 }
        val expected =
            mapOf("EditorScreen.kt" to 1, "KeyMissingScreen.kt" to 1, "RestoreScreen.kt" to 1, "TagsScreen.kt" to 1)
        assertEquals(expected, found, "a secret field must use rememberSecretFieldState")
        val saveable = Regex(
            """\brememberTextFieldState\(|rememberSaveable\s*(?:<[^>]*>)?\s*(?:\([^)]*\))?\s*\{\s*TextFieldState""",
        )
        val saved = productionSources().flatMap { file ->
            code(file).filter { saveable.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
        }
        assertEquals(emptyList(), saved, "text field state in saveable state")
        val holderFile = File(src, "main/kotlin/app/privatediary/ui/components/SecretFieldState.kt")
        val holder = code(holderFile).joinToString("\n")
        assertTrue("SavedStateHandle" !in holder, "the secret holder has no SavedStateHandle")
        assertEquals(
            listOf("val key = rememberSaveable { UUID.randomUUID().toString() }"),
            holder.lines().map { it.trim() }.filter { "rememberSaveable" in it && !it.startsWith("import") },
            "the holder saves the random name of a field, nothing else",
        )
    }

    /** The lines of [file] that are code, not KDoc or comments. */
    private fun code(file: File): List<String> =
        file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }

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
