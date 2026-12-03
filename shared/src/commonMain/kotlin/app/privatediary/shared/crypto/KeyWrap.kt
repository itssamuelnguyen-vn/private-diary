package app.privatediary.shared.crypto

/**
 * AD used when wrapping the DEK (SPEC 6.2): every keyfile slot has its own AD, so slots cannot be swapped.
 * [BIO] is passed to `Cipher.updateAAD` of the Keystore GCM key (the only exception to libsodium-only, SPEC 6.3).
 */
object KeyWrapAd {
    const val PASS = "pd-keywrap-v1|pass"
    const val RECOVERY = "pd-keywrap-v1|recovery"
    const val BIO = "pd-keywrap-v1|bio"
}

/** DEK: the 32-byte random data key, generated once at setup (SPEC 6.2). */
object Dek {
    const val SIZE_BYTES = 32
}
