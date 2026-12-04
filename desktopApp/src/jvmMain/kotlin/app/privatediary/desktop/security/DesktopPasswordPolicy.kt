package app.privatediary.desktop.security

import app.privatediary.shared.crypto.Password
import com.nulabinc.zxcvbn.Zxcvbn

/**
 * The desktop password rule (SPEC 4.1, 5.1, 5.4): at least [MIN_CHARS] characters, counted as code points after NFC
 * (as the KDF sees the password), and a zxcvbn score of at least [MIN_SCORE]. It applies to the desktop password
 * (setup, change) and to every transfer password of a `.pdpkg` export, and it is enforced in the core, not only on
 * the screens.
 *
 * zxcvbn works on the typed `CharSequence` (SPEC 6.6 known limit: the text field already holds it as a `String`);
 * its result object is wiped after the score is read. The length is counted on the [Password] bytes, so the core
 * makes no extra NFC `String` of the password (review 5b #7b).
 */
object DesktopPasswordPolicy {
    const val MIN_CHARS: Int = 10
    const val MIN_SCORE: Int = 3
    const val MAX_SCORE: Int = 4

    /** Words a password must not lean on (zxcvbn "user inputs"), besides the device name. */
    val APP_WORDS: List<String> = listOf("nhật ký", "nhat ky", "nhatky", "privatediary", "private diary", "diary")

    /** Why a password is refused, or [OK]. */
    enum class Verdict { OK, TOO_SHORT, TOO_WEAK }

    private val zxcvbn by lazy { Zxcvbn() }

    /** At least [MIN_CHARS] code points after NFC. */
    fun isLongEnough(password: Password): Boolean = password.codePointCount() >= MIN_CHARS

    /**
     * zxcvbn score 0..[MAX_SCORE] of [password] (the typed text; NFC is not needed for the estimate). [extraWords]
     * (e.g. the device name) and [APP_WORDS] lower the score of passwords built from them. Empty text scores 0.
     */
    fun score(password: CharSequence, extraWords: List<String> = emptyList()): Int {
        if (password.isEmpty()) return 0
        val strength = zxcvbn.measure(password, APP_WORDS + extraWords.filter { it.isNotBlank() })
        return try {
            strength.score
        } finally {
            strength.wipe()
        }
    }

    /** The verdict for [typed], already turned into [password] by the caller (length is checked first). */
    fun verdict(password: Password, typed: CharSequence, extraWords: List<String> = emptyList()): Verdict = when {
        !isLongEnough(password) -> Verdict.TOO_SHORT
        score(typed, extraWords) < MIN_SCORE -> Verdict.TOO_WEAK
        else -> Verdict.OK
    }
}
