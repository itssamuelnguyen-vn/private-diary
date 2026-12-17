package app.privatediary.shared.crypto

/**
 * Whether two typed secrets are the same (a new password and its confirmation), compared with `sodium_memcmp`, in
 * constant time for a given length (SPEC 6.7). The length itself is not secret: both texts are on the user's own
 * screen. The UTF-16 copies made for the comparison are wiped.
 *
 * @param memcmp the comparison of two arrays of the same length; a test gives a plain one where libsodium cannot load.
 */
fun sameSecret(
    a: CharSequence,
    b: CharSequence,
    memcmp: (ByteArray, ByteArray) -> Boolean = { x, y -> Sodium.primitives.memcmp(x, y) },
): Boolean {
    if (a.length != b.length) return false
    val x = a.utf16()
    val y = b.utf16()
    return try {
        memcmp(x, y)
    } finally {
        x.wipe()
        y.wipe()
    }
}

/** Both bytes of every UTF-16 unit, high byte first. */
private fun CharSequence.utf16(): ByteArray {
    val out = ByteArray(length * 2)
    for (i in indices) {
        out[2 * i] = (this[i].code shr Byte.SIZE_BITS).toByte()
        out[2 * i + 1] = this[i].code.toByte()
    }
    return out
}
