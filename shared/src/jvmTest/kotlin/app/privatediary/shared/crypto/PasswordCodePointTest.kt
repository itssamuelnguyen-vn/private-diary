package app.privatediary.shared.crypto

import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Review 5b #7b: password length counted on the NFC UTF-8 bytes, equal to the code points of the NFC text. */
class PasswordCodePointTest {
    // PUBLIC FIXTURE: Unicode sample text, not a real password.
    private val composed = "Nhật ký"
    private val decomposed = "Nhật ký"

    @Test
    fun `precomposed and combining Vietnamese count the same code points`() {
        Password.fromChars(composed).use { a ->
            Password.fromChars(decomposed).use { b ->
                assertEquals(7, a.codePointCount())
                assertEquals(7, b.codePointCount())
            }
        }
    }

    @Test
    fun `a character outside the BMP counts as one code point`() {
        Password.fromChars("a😀b").use { assertEquals(3, it.codePointCount()) }
    }

    @Test
    fun `an empty password has no code points`() {
        Password.fromChars("").use { assertEquals(0, it.codePointCount()) }
    }

    @Test
    fun `the count equals the code points of the NFC string for mixed text`() {
        // PUBLIC FIXTURE: sample text covering 1- to 4-byte UTF-8 sequences, not a real password.
        val samples = listOf("abc", "été", "中文", "x𝄞y", " spaced ", "é̂")
        for (sample in samples) {
            val nfc = Normalizer.normalize(sample, Normalizer.Form.NFC)
            Password.fromChars(sample).use { assertEquals(nfc.codePointCount(0, nfc.length), it.codePointCount()) }
        }
    }

    @Test
    fun `counting after close is refused`() {
        val password = Password.fromChars("abcdefghij")
        password.close()
        assertFailsWith<IllegalStateException> { password.codePointCount() }
    }
}
