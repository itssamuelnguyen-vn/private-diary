package app.privatediary.desktop.ui

import app.privatediary.desktop.security.DesktopPasswordPolicy.Verdict
import app.privatediary.shared.crypto.sameSecret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The 4-bar meter of docs/design/desktop-ui.md section 7 (Yếu, Trung bình, Mạnh, Rất mạnh). */
class PasswordStrengthTest {
    @Test
    fun `nothing typed shows no bar`() {
        assertEquals(0, NewPasswordCheck(Verdict.TOO_SHORT, 0, false).bars(typed = false))
    }

    @Test
    fun `an accepted password shows its zxcvbn score, at least one bar`() {
        assertEquals(3, NewPasswordCheck(Verdict.OK, 3, true).bars(typed = true))
        assertEquals(4, NewPasswordCheck(Verdict.OK, 4, true).bars(typed = true))
    }

    @Test
    fun `the confirmation is compared in full, length included`() {
        assertTrue(sameSecret("Mật khẩu dài 1", "Mật khẩu dài 1"))
        assertFalse(sameSecret("Mật khẩu dài 1", "Mật khẩu dài 2"))
        assertFalse(sameSecret("Mật khẩu dài 1", "Mật khẩu dài"))
        assertFalse(sameSecret("a", "b"))
        assertTrue(sameSecret("", ""))
        // Same low byte (0x41), different high byte (0x01): both bytes of a UTF-16 unit are compared.
        assertFalse(sameSecret("A", "Ł"))
    }

    @Test
    fun `a refused password never looks strong`() {
        assertEquals(1, NewPasswordCheck(Verdict.TOO_WEAK, 0, false).bars(typed = true))
        assertEquals(2, NewPasswordCheck(Verdict.TOO_SHORT, 4, false).bars(typed = true))
    }
}
