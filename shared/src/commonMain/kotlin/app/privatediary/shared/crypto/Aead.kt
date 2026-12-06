package app.privatediary.shared.crypto

/** An AEAD ciphertext together with its nonce. */
class Sealed(val nonce: ByteArray, val ciphertext: ByteArray)

/**
 * XChaCha20-Poly1305 (SPEC 6.1): 32-byte key, a NEW random 24-byte nonce for every encryption, always with AD.
 * A failed decryption throws [CryptoException.AuthenticationFailed] and never returns unauthenticated data.
 */
class Aead(private val sodium: SodiumPrimitives = Sodium.primitives) {

    fun seal(key: ByteArray, plaintext: ByteArray, ad: ByteArray): Sealed {
        requireSize(key, KEY_BYTES, "AEAD key")
        val nonce = sodium.randomBytes(NONCE_BYTES)
        return Sealed(nonce, sodium.aeadEncrypt(plaintext, ad, nonce, key))
    }

    fun open(key: ByteArray, sealed: Sealed, ad: ByteArray): ByteArray {
        requireSize(key, KEY_BYTES, "AEAD key")
        requireSize(sealed.nonce, NONCE_BYTES, "AEAD nonce")
        val plaintext = if (sealed.ciphertext.size < TAG_BYTES) {
            null
        } else {
            sodium.aeadDecrypt(sealed.ciphertext, ad, sealed.nonce, key)
        }
        return plaintext ?: throw CryptoException.AuthenticationFailed()
    }

    companion object {
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 24
        const val TAG_BYTES = 16
    }
}

internal fun requireSize(bytes: ByteArray, expected: Int, what: String) {
    if (bytes.size != expected) throw CryptoException.InvalidInput("Wrong size: $what")
}

/**
 * [key] has [expected] bytes and is not all zero: a key that was already wiped (used after `close`, or wiped twice)
 * must never encrypt anything, since everyone could open the result. Reveals nothing about a real key.
 */
internal fun requireLiveKey(key: ByteArray, expected: Int, what: String) {
    requireSize(key, expected, what)
    if (key.fold(0) { acc, b -> acc or b.toInt() } == 0) throw CryptoException.InvalidInput("All-zero key: $what")
}
