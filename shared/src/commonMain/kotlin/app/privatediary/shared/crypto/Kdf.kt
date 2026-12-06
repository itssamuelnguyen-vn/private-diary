package app.privatediary.shared.crypto

/** 8-character context and id of each subkey in the key tree (SPEC 6.2). */
enum class KdfContext(val label: String, val subkeyId: Long) {
    /** KEK_rec = kdf(id 1, "pdrecov_") from the recovery key. */
    RECOVERY("pdrecov_", 1),

    /** SQLCipher key = kdf(id 1, "pdsqlcph") from the DEK. */
    SQLCIPHER("pdsqlcph", 1),

    /** kdf(id 2, "pdbackup") from the DEK: seals the KEK copies kept for backups (SPEC 6.2, 7.3, [KekCopies]). */
    BACKUP("pdbackup", 2),
}

/** Subkey derivation with `crypto_kdf_derive_from_key` (BLAKE2b, SPEC 6.1). */
class Kdf(private val sodium: SodiumPrimitives = Sodium.primitives) {

    /** Returns the subkey; the caller must [wipe] it. */
    fun derive(masterKey: ByteArray, context: KdfContext, outputBytes: Int = KEY_BYTES): ByteArray =
        deriveRaw(masterKey, context.subkeyId, context.label, outputBytes)

    internal fun deriveRaw(masterKey: ByteArray, subkeyId: Long, label: String, outputBytes: Int): ByteArray {
        requireSize(masterKey, KEY_BYTES, "KDF master key")
        val context = label.encodeToByteArray()
        requireSize(context, CONTEXT_BYTES, "KDF context")
        if (outputBytes !in MIN_OUTPUT_BYTES..MAX_OUTPUT_BYTES) {
            throw CryptoException.InvalidInput("Wrong subkey length")
        }
        return sodium.kdfDerive(outputBytes, subkeyId, context, masterKey)
    }

    companion object {
        const val KEY_BYTES = 32
        const val CONTEXT_BYTES = 8
        private const val MIN_OUTPUT_BYTES = 16
        private const val MAX_OUTPUT_BYTES = 64
    }
}

/** Compares secrets (tokens, MACs, confirmation codes) with `sodium_memcmp` in constant time (SPEC 6.1, 6.7). */
fun secretEquals(a: ByteArray, b: ByteArray, sodium: SodiumPrimitives = Sodium.primitives): Boolean =
    a.size == b.size && (a.isEmpty() || sodium.memcmp(a, b))
