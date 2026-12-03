package app.privatediary.shared.crypto

/**
 * Direct libsodium calls (SPEC 6.1). Each function maps to exactly one libsodium function and contains no other
 * cryptographic logic: every construction (key wrapping, keyfile, streams) lives in the layers above and goes
 * through this interface only.
 *
 * Implementations: lazysodium-android (androidMain) and lazysodium-java (jvmMain). Input sizes are checked by the
 * layers above before calling.
 */
// TooManyFunctions: one function per libsodium function by design (SPEC 6.1); grows with the SPEC 6.1 list.
@Suppress("TooManyFunctions")
interface SodiumPrimitives {
    /** `randombytes_buf`. */
    fun randomBytes(size: Int): ByteArray

    /** `crypto_aead_xchacha20poly1305_ietf_encrypt`: returns the ciphertext with its 16-byte tag. */
    fun aeadEncrypt(message: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray

    /** `crypto_aead_xchacha20poly1305_ietf_decrypt`: returns null when authentication fails. */
    fun aeadDecrypt(ciphertext: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray?

    /** `crypto_pwhash` with `ALG_ARGON2ID13`. */
    fun argon2id(outputBytes: Int, password: ByteArray, salt: ByteArray, opsLimit: Long, memLimitBytes: Long): ByteArray

    /** `crypto_kdf_derive_from_key` (BLAKE2b). */
    fun kdfDerive(outputBytes: Int, subkeyId: Long, context: ByteArray, key: ByteArray): ByteArray

    /** Unkeyed `crypto_generichash` (BLAKE2b). */
    fun blake2b(outputBytes: Int, input: ByteArray): ByteArray

    /** `crypto_secretstream_xchacha20poly1305_init_push`: writes the header into [header]. */
    fun secretStreamInitPush(key: ByteArray, header: ByteArray): SecretStreamState

    /** `crypto_secretstream_xchacha20poly1305_push`. */
    fun secretStreamPush(state: SecretStreamState, message: ByteArray, ad: ByteArray?, tag: Byte): ByteArray

    /** `crypto_secretstream_xchacha20poly1305_init_pull`: null when the header is invalid. */
    fun secretStreamInitPull(header: ByteArray, key: ByteArray): SecretStreamState?

    /** `crypto_secretstream_xchacha20poly1305_pull`: null when authentication fails. */
    fun secretStreamPull(state: SecretStreamState, ciphertext: ByteArray, ad: ByteArray?): SecretStreamPulled?

    /** `sodium_memcmp` (constant time). Both arrays must have the same length. */
    fun memcmp(a: ByteArray, b: ByteArray): Boolean

    /** `crypto_box_keypair` (X25519): fills [publicKey] and [secretKey]. */
    fun boxKeypair(publicKey: ByteArray, secretKey: ByteArray)

    /** `crypto_box_seal`: null when libsodium refuses the public key (e.g. a low-order point). */
    fun boxSeal(message: ByteArray, recipientPublicKey: ByteArray): ByteArray?

    /** `crypto_box_seal_open`: null when authentication fails. */
    fun boxSealOpen(ciphertext: ByteArray, publicKey: ByteArray, secretKey: ByteArray): ByteArray?

    /** `crypto_hash_sha256`. */
    fun sha256(input: ByteArray): ByteArray
}

/** libsodium secretstream state (holds key material). [close] wipes it from memory. */
interface SecretStreamState : AutoCloseable

class SecretStreamPulled(val message: ByteArray, val tag: Byte)

/** libsodium implementation for the current platform; `sodium_init` runs once on first use. */
object Sodium {
    val primitives: SodiumPrimitives by lazy { platformSodium() }
}

internal expect fun platformSodium(): SodiumPrimitives

/** Wipes sensitive data from memory (SPEC 6.6). */
fun ByteArray.wipe() {
    fill(0)
}
