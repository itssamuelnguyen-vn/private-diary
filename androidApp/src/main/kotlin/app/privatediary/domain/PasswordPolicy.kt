package app.privatediary.domain

import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.sameSecret
import com.nulabinc.zxcvbn.Zxcvbn
import java.text.Normalizer

/**
 * SPEC 4.1 step 2: at least 10 characters (NFC code points, as the KDF sees them) and a zxcvbn score ≥ 3; the
 * confirmation compared with [matches].
 *
 * @param equal compares two arrays of the same length in constant time (`sodium_memcmp`); a JVM test gives a plain one.
 */
class PasswordPolicy(
    private val scorer: (CharSequence) -> Int = ::zxcvbnScore,
    private val equal: (ByteArray, ByteArray) -> Boolean = { a, b -> Sodium.primitives.memcmp(a, b) },
) {

    class Evaluation(val length: Int, val score: Int) {
        val longEnough: Boolean get() = length >= MIN_LENGTH
        val strongEnough: Boolean get() = score >= MIN_SCORE
        val acceptable: Boolean get() = longEnough && strongEnough
    }

    fun evaluate(password: CharSequence): Evaluation {
        val nfc = Normalizer.normalize(password, Normalizer.Form.NFC)
        val length = nfc.codePointCount(0, nfc.length)
        return Evaluation(length, if (length == 0) 0 else scorer(password))
    }

    /** Whether a new password was typed twice the same (SPEC 6.7: [sameSecret], never `==`). */
    fun matches(password: CharSequence, repeat: CharSequence): Boolean =
        password.isNotEmpty() && sameSecret(password, repeat, equal)

    companion object {
        const val MIN_LENGTH = 10
        const val MIN_SCORE = 3
        const val MAX_SCORE = 4

        private val zxcvbn by lazy { Zxcvbn() }

        private fun zxcvbnScore(password: CharSequence): Int = zxcvbn.measure(password).score
    }
}
