package app.privatediary.security

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * SPEC 9.1 (T3, T4): every secure text field of the Android app goes through `PasswordField` or `RecoveryKeyField`
 * (ui/components/Inputs.kt), which hide the text from accessibility, turn off keyboard learning and suggestions,
 * and give no copy or cut. A secure field written anywhere else would skip those protections.
 */
class SecureFieldsOnlyThroughWrappersTest {
    private val root = File("src/main/kotlin/app/privatediary")
    private val secureField = Regex("""\b(?:Basic|Outlined)?SecureTextField\b""")

    @Test
    fun `secure text fields appear only inside the two wrappers`() {
        val outside = root.walkTopDown().filter { it.extension == "kt" }
            .filter { it.invariantSeparatorsPath.endsWith("ui/components/Inputs.kt").not() }
            .filter { file -> file.readLines().any { secureField.containsMatchIn(it) } }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toList()
        assertEquals(emptyList(), outside, "use PasswordField or RecoveryKeyField")
    }

    @Test
    fun `inside the wrappers file each secure field is hidden from accessibility`() {
        val text = File(root, "ui/components/Inputs.kt").readText()
        val fields = Regex("""\bOutlinedSecureTextField\(""").findAll(text).count()
        val masked = Regex("""secretForAccessibility\(state\)""").findAll(text).count()
        assertEquals(2, fields)
        assertEquals(fields, masked, "every OutlinedSecureTextField needs secretForAccessibility")
    }
}
