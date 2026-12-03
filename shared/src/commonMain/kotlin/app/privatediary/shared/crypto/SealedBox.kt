package app.privatediary.shared.crypto

/**
 * X25519 key pair for sealed boxes. A plain class (not a `data class`), so no `toString` prints the secret key.
 * [close] wipes the secret key from memory (SPEC 6.6).
 */
class BoxKeyPair(val publicKey: ByteArray, val secretKey: ByteArray) : AutoCloseable {
    init {
        requireSize(publicKey, SealedBox.PUBLIC_KEY_BYTES, "box public key")
        requireSize(secretKey, SealedBox.SECRET_KEY_BYTES, "box secret key")
    }

    override fun close() = secretKey.wipe()
}

/**
 * X25519 sealed box through `crypto_box_seal` / `crypto_box_seal_open` (SPEC 6.1): encrypts a small value (the key
 * of a `.pdpkg` package, SPEC 5.4) to a recipient's public key, so only the matching secret key opens it. A new
 * ephemeral key pair is made inside libsodium for every seal. The sender stays anonymous: a sealed box proves nothing
 * about who made it. A failed open throws [CryptoException.AuthenticationFailed] and never returns data.
 */
class SealedBox(private val sodium: SodiumPrimitives = Sodium.primitives) {

    fun generateKeyPair(): BoxKeyPair {
        val publicKey = ByteArray(PUBLIC_KEY_BYTES)
        val secretKey = ByteArray(SECRET_KEY_BYTES)
        sodium.boxKeypair(publicKey, secretKey)
        return BoxKeyPair(publicKey, secretKey)
    }

    fun seal(recipientPublicKey: ByteArray, message: ByteArray): ByteArray {
        requireSize(recipientPublicKey, PUBLIC_KEY_BYTES, "box public key")
        return sodium.boxSeal(message, recipientPublicKey) ?: throw CryptoException.InvalidInput("Invalid public key")
    }

    fun open(recipient: BoxKeyPair, sealed: ByteArray): ByteArray {
        val message = if (sealed.size < SEAL_BYTES) {
            null
        } else {
            sodium.boxSealOpen(sealed, recipient.publicKey, recipient.secretKey)
        }
        return message ?: throw CryptoException.AuthenticationFailed()
    }

    companion object {
        const val PUBLIC_KEY_BYTES = 32
        const val SECRET_KEY_BYTES = 32

        /** Overhead of a sealed box: ephemeral public key (32 B) + Poly1305 tag (16 B). */
        const val SEAL_BYTES = 48
    }
}
