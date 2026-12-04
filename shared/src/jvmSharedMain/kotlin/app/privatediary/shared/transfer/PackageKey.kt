package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.wipe

/**
 * The package key PK of a verified package and the prefix it was verified with, for [PackageReader.read] (no second
 * key derivation). Security: holds key material; [close] wipes PK, and the caller must close it (`use { }`).
 */
class PackageKey internal constructor(internal val pk: ByteArray, internal val prefix: ByteArray) : AutoCloseable {
    override fun close() = pk.wipe()

    override fun toString() = "PackageKey(***)"
}
