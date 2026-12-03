package app.privatediary.domain

import app.privatediary.shared.crypto.RecoveryKey

/** SPEC 4.1 step 4: the user re-types 2 randomly chosen groups to prove the recovery key was written down. */
object RecoveryConfirmation {
    private const val BYTE_VALUES = 256

    /**
     * Two distinct group indices, uniform over [groupCount], from [randomBytes] (libsodium `randombytes_buf`;
     * `java.util.Random` is banned, SPEC 6.7). Bytes that would bias the result are skipped, not folded.
     */
    fun pickTwoGroups(
        randomBytes: (Int) -> ByteArray,
        groupCount: Int = RecoveryKey.GROUP_COUNT,
    ): Pair<Int, Int> {
        val limit = BYTE_VALUES - BYTE_VALUES % groupCount
        fun draw(): Int {
            while (true) {
                val b = randomBytes(1)[0].toInt() and 0xFF
                if (b < limit) return b % groupCount
            }
        }
        val first = draw()
        var second = draw()
        while (second == first) second = draw()
        return first to second
    }

    /** Same input rules as `RecoveryKey.parse`: no spaces or `-`, any case, `0→O`, `1→I`, `8→B`. */
    fun normalize(typed: String): String = buildString {
        for (c in typed) {
            if (c.isWhitespace() || c == '-') continue
            append(
                when (val u = c.uppercaseChar()) {
                    '0' -> 'O'
                    '1' -> 'I'
                    '8' -> 'B'
                    else -> u
                },
            )
        }
    }

    /** Compares with [constantTimeEquals] (`sodium_memcmp`, SPEC 6.7): part of the key is a secret. */
    fun matches(expected: String, typed: String, constantTimeEquals: (ByteArray, ByteArray) -> Boolean): Boolean {
        val a = expected.encodeToByteArray()
        val b = normalize(typed).encodeToByteArray()
        return a.size == b.size && constantTimeEquals(a, b)
    }
}
