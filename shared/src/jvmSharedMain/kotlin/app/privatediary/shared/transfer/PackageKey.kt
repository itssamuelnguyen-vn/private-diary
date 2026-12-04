package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.wipe

/**
 * The package key PK of a verified package, the prefix it was verified with, and the SHA-256 of the manifest and of
 * every item line pass 1 saw, for [PackageReader.read]: no second key derivation, and pass 2 must read exactly what
 * the confirmation list showed (the sender knows PK and could make a second stream under the same header).
 * Security: holds key material; [close] wipes PK and the hashes, and the caller must close it (`use { }`).
 */
class PackageKey internal constructor(
    internal val pk: ByteArray,
    internal val prefix: ByteArray,
    internal val seen: PassFingerprint,
) : AutoCloseable {
    override fun close() {
        pk.wipe()
        seen.wipe()
    }

    override fun toString() = "PackageKey(***)"
}

/** SHA-256 of the manifest bytes and of each item line, in order, as pass 1 read them. */
internal class PassFingerprint(val manifest: ByteArray, val items: List<ByteArray>) {
    fun wipe() {
        manifest.wipe()
        items.forEach { it.wipe() }
    }
}
