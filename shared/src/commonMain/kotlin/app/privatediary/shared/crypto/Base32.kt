package app.privatediary.shared.crypto

/**
 * RFC 4648 Base32 (alphabet `A–Z2–7`, no padding). Only a way to show bytes as text for the recovery key, not a
 * cryptographic algorithm. Decoding is strict: uppercase only, valid length, trailing bits must be zero.
 */
internal object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val BITS_PER_CHAR = 5
    private const val BITS_PER_BYTE = 8
    private const val CHAR_MASK = 0x1F
    private const val BYTE_MASK = 0xFF

    /** Remainders (length mod 8) that unpadded Base32 can never have. */
    private val INVALID_REMAINDERS = setOf(1, 3, 6)

    fun isAlphabetChar(c: Char): Boolean = ALPHABET.indexOf(c) >= 0

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * BITS_PER_BYTE + BITS_PER_CHAR - 1) / BITS_PER_CHAR)
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl BITS_PER_BYTE) or (b.toInt() and BYTE_MASK)
            bits += BITS_PER_BYTE
            while (bits >= BITS_PER_CHAR) {
                bits -= BITS_PER_CHAR
                out.append(ALPHABET[(buffer shr bits) and CHAR_MASK])
            }
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (BITS_PER_CHAR - bits)) and CHAR_MASK])
        return out.toString()
    }

    /** Returns null unless [text] is canonical Base32. */
    fun decode(text: String): ByteArray? {
        if (text.length % BITS_PER_BYTE in INVALID_REMAINDERS || !text.all(::isAlphabetChar)) return null
        val out = ByteArray(text.length * BITS_PER_CHAR / BITS_PER_BYTE)
        var buffer = 0
        var bits = 0
        var index = 0
        for (c in text) {
            buffer = (buffer shl BITS_PER_CHAR) or ALPHABET.indexOf(c)
            bits += BITS_PER_CHAR
            if (bits >= BITS_PER_BYTE) {
                bits -= BITS_PER_BYTE
                out[index++] = (buffer shr bits).toByte()
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        return out.takeIf { buffer == 0 }
    }
}
