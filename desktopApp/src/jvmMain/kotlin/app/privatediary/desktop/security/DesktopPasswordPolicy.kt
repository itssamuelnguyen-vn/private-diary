package app.privatediary.desktop.security

import java.text.Normalizer

/**
 * Desktop password rule of phase 5b: at least 10 characters, counted as code points after NFC (as the KDF sees the
 * password). The zxcvbn score ≥ 3 of SPEC 4.1 joins it in phase 5c with the setup screen.
 */
object DesktopPasswordPolicy {
    const val MIN_CHARS: Int = 10

    fun isLongEnough(password: CharSequence): Boolean {
        val nfc = Normalizer.normalize(password, Normalizer.Form.NFC)
        return nfc.codePointCount(0, nfc.length) >= MIN_CHARS
    }
}
