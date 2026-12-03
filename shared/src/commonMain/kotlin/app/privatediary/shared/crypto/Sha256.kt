package app.privatediary.shared.crypto

/** SHA-256 through `crypto_hash_sha256` (SPEC 6.1: image integrity). */
class Sha256(private val sodium: SodiumPrimitives = Sodium.primitives) {

    fun hash(input: ByteArray): ByteArray = sodium.sha256(input)

    companion object {
        const val BYTES = 32
    }
}
