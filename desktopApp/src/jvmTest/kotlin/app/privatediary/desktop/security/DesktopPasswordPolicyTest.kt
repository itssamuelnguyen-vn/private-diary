package app.privatediary.desktop.security

import app.privatediary.desktop.randomPasswordText
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SPEC 4.1, 5.1, 5.4: at least 10 characters after NFC and a zxcvbn score of at least 3. */
class DesktopPasswordPolicyTest {
    private fun verdict(text: String, extra: List<String> = emptyList()) =
        Password.fromChars(text).use { DesktopPasswordPolicy.verdict(it, text, extra) }

    @Test
    fun `length is counted in code points after NFC`() {
        val nineComposed = "Qv7#mZ!p\u1EA1"
        val nineDecomposed = Normalizer.normalize(nineComposed, Normalizer.Form.NFD)
        assertEquals(10, nineDecomposed.length)
        assertEquals(DesktopPasswordPolicy.Verdict.TOO_SHORT, verdict(nineComposed))
        assertEquals(DesktopPasswordPolicy.Verdict.TOO_SHORT, verdict(nineDecomposed))
    }

    @Test
    fun `a random password is accepted`() {
        assertEquals(DesktopPasswordPolicy.Verdict.OK, verdict(randomPasswordText()))
    }

    @Test
    fun `common passwords of ten or more characters are too weak`() {
        // TEST FIXTURE ONLY — not a real secret
        for (weak in listOf("0123456789", "password123", "1q2w3e4r5t", "abcabcabcabc")) {
            assertEquals(DesktopPasswordPolicy.Verdict.TOO_WEAK, verdict(weak), weak)
        }
    }

    @Test
    fun `a password built from the app name scores lower than without the app words`() {
        // TEST FIXTURE ONLY — not a real secret
        val built = "privatediary"
        assertTrue(DesktopPasswordPolicy.score(built) < DesktopPasswordPolicy.MIN_SCORE)
    }

    @Test
    fun `the device name lowers the score of a password built from it`() {
        // TEST FIXTURE ONLY — not a real secret: a name zxcvbn does not know
        val device = "quaxolibrentvy"
        val password = "quaxolibrentvy"
        assertTrue(DesktopPasswordPolicy.score(password, listOf(device)) < DesktopPasswordPolicy.score(password))
    }

    @Test
    fun `empty text scores zero`() {
        assertEquals(0, DesktopPasswordPolicy.score(""))
    }
}
