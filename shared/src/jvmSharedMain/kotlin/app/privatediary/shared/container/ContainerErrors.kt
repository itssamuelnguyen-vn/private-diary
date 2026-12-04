package app.privatediary.shared.container

import kotlinx.serialization.Serializable

/**
 * The exceptions a format throws for what the shared envelope and archive code detect: `.pdbak` throws its
 * BackupException, `.pdpkg` its PackageException. Messages never contain diary content or key material.
 */
internal interface ContainerErrors {
    /** Wrong magic: another format, or not a file of this app. */
    fun notThisFormat(): Exception

    fun newerVersion(version: Int): Exception

    fun headerTooLarge(): Exception

    fun corrupted(reason: String, cause: Throwable? = null): Exception

    fun badArchive(reason: String, cause: Throwable? = null): Exception

    fun tooLarge(what: String): Exception
}

/** Throws [error] unless [condition] holds (like `require`, with the format's own exception). */
internal inline fun ensureThat(condition: Boolean, error: () -> Exception) {
    if (!condition) throw error()
}

/** The only key derivation of the headers (SPEC 6.1). */
internal const val ARGON2ID13 = "argon2id13"

/** Argon2id parameters and salt as written in a header (SPEC 7.2, 5.4). */
@Serializable
internal data class KdfJson(val alg: String, val ops: Long, val mem: Long, val salt: String)

/** An AEAD key wrap as written in a header: nonce 24 B, ciphertext 48 B (key 32 B + tag 16 B). */
@Serializable
internal data class WrapJson(val nonce: String, val ct: String)
