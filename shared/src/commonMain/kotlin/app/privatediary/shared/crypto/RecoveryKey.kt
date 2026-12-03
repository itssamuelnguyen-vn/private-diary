package app.privatediary.shared.crypto

/**
 * Recovery key: 32 random bytes, never stored (SPEC 6.2). Shown as 14 groups of 4 Base32 characters:
 * 13 data groups (52 characters) plus 1 check group = the first 4 characters of Base32(BLAKE2b-256(key)).
 * [close] wipes the key from memory.
 */
class RecoveryKey private constructor(
    internal val bytes: ByteArray,
    private val sodium: SodiumPrimitives,
) : AutoCloseable {

    /** 14 groups of 4 characters for display. A `String` because it must be drawn on screen (SPEC 6.6 limit). */
    fun groups(): List<String> = (Base32.encode(bytes) + checkGroup(bytes, sodium)).chunked(GROUP_LENGTH)

    fun toDisplayString(): String = groups().joinToString(" ")

    override fun close() = bytes.wipe()

    companion object {
        const val SIZE_BYTES = 32
        const val GROUP_COUNT = 14
        const val GROUP_LENGTH = 4
        private const val DATA_CHARS = 52
        private const val HASH_BYTES = 32

        fun generate(sodium: SodiumPrimitives = Sodium.primitives): RecoveryKey =
            RecoveryKey(sodium.randomBytes(SIZE_BYTES), sodium)

        /** Test fixtures only. */
        internal fun fromBytes(bytes: ByteArray, sodium: SodiumPrimitives): RecoveryKey {
            requireSize(bytes, SIZE_BYTES, "recovery key")
            return RecoveryKey(bytes, sodium)
        }

        /**
         * Parses a typed recovery key: drops whitespace and `-`, ignores case, maps `0→O`, `1→I`, `8→B`.
         * Wrong length, unknown characters, non-zero trailing bits or a wrong check group throw
         * [CryptoException.RecoveryKeyTypo] without deriving any key.
         */
        fun parse(input: CharSequence, sodium: SodiumPrimitives = Sodium.primitives): RecoveryKey {
            val normalized = normalize(input)
            val key = normalized?.let { Base32.decode(it.substring(0, DATA_CHARS)) }
            val typedCheck = normalized?.substring(DATA_CHARS)
            if (key == null || typedCheck == null || !checkGroupMatches(key, typedCheck, sodium)) {
                key?.wipe()
                throw CryptoException.RecoveryKeyTypo()
            }
            return RecoveryKey(key, sodium)
        }

        private fun checkGroupMatches(key: ByteArray, typedCheck: String, sodium: SodiumPrimitives): Boolean =
            secretEquals(checkGroup(key, sodium).encodeToByteArray(), typedCheck.encodeToByteArray(), sodium)

        private fun normalize(input: CharSequence): String? {
            val out = StringBuilder(GROUP_COUNT * GROUP_LENGTH)
            for (raw in input) {
                if (raw.isWhitespace() || raw == '-') continue
                out.append(
                    when (val upper = raw.uppercaseChar()) {
                        '0' -> 'O'
                        '1' -> 'I'
                        '8' -> 'B'
                        else -> upper
                    },
                )
            }
            return out.takeIf { it.length == GROUP_COUNT * GROUP_LENGTH && it.all(Base32::isAlphabetChar) }?.toString()
        }

        private fun checkGroup(key: ByteArray, sodium: SodiumPrimitives): String {
            val hash = sodium.blake2b(HASH_BYTES, key)
            return Base32.encode(hash).take(GROUP_LENGTH).also { hash.wipe() }
        }
    }
}
