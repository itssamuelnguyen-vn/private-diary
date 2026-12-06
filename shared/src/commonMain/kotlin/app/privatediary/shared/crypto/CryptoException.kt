package app.privatediary.shared.crypto

/**
 * Every error raised by the crypto core. Messages never contain data, keys or passwords (CLAUDE.md).
 * No error is swallowed: a failed decryption always throws and never returns unauthenticated data (SPEC 6.7).
 */
sealed class CryptoException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** AEAD or secretstream authentication failed: wrong key, or ciphertext/nonce/AD modified or truncated. */
    class AuthenticationFailed : CryptoException("Authentication of encrypted data failed")

    class WrongPassword(cause: Throwable? = null) : CryptoException("Wrong password", cause)

    class WrongRecoveryKey(cause: Throwable? = null) : CryptoException("Wrong recovery key", cause)

    /** Recovery key mistyped (length, unknown character, check group): detected before any key derivation. */
    class RecoveryKeyTypo : CryptoException("Recovery key mistyped")

    /** Argon2id parameters outside the allowed range (SPEC 6.1): rejected before the KDF runs. */
    class KdfParamsOutOfRange : CryptoException("KDF parameters outside the allowed range")

    class KdfFailed : CryptoException("Argon2id failed (out of memory?)")

    /** Wrong input size or API misuse. */
    class InvalidInput(reason: String) : CryptoException(reason)

    /** Malformed stream: data after TAG_FINAL, unexpected tag, oversized chunk. */
    class StreamFormat(reason: String) : CryptoException(reason)

    /** The stream ended without TAG_FINAL: the data was truncated (SPEC 6.4). */
    class TruncatedStream : CryptoException("Data truncated (missing TAG_FINAL)")

    class MalformedKeyfile(reason: String, cause: Throwable? = null) : CryptoException(reason, cause)

    class UnsupportedKeyfileVersion : CryptoException("Unsupported keyfile version")

    class KeyfileNotFound : CryptoException("No keyfile yet")

    class KeyfileWriteFailed(reason: String, cause: Throwable? = null) : CryptoException(reason, cause)

    /** A stored KEK copy (SPEC 7.3) that is not copy format version 1: rejected before anything is decrypted. */
    class MalformedKekCopy(reason: String, cause: Throwable? = null) : CryptoException(reason, cause)
}
