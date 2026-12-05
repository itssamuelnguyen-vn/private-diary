package app.privatediary.desktop.ui

import app.privatediary.desktop.security.DesktopPasswordPolicy.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals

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
    fun `a refused password never looks strong`() {
        assertEquals(1, NewPasswordCheck(Verdict.TOO_WEAK, 0, false).bars(typed = true))
        assertEquals(2, NewPasswordCheck(Verdict.TOO_SHORT, 4, false).bars(typed = true))
    }
}
