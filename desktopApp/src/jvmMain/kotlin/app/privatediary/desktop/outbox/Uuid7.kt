package app.privatediary.desktop.outbox

import app.privatediary.shared.crypto.Sodium

/**
 * Copy of the Android `data/Uuid7` (phase 5b decision: copied, not moved, so androidApp stays untouched).
 * UUIDv7 (RFC 9562) ids (SPEC 3.1): a 48-bit millisecond timestamp, then random bits, so ids sort by creation time
 * and phone and laptop never collide. The random part comes from libsodium `randombytes_buf` (SPEC 6.7).
 */
object Uuid7 {
    private const val RANDOM_BYTES = 10
    private const val TIMESTAMP_BYTES = 6
    private const val BITS_PER_BYTE = 8
    private const val VERSION_7 = 0x70
    private const val VARIANT_RFC = 0x80
    private const val LOW_NIBBLE = 0x0F
    private const val LOW_SIX_BITS = 0x3F
    private const val VERSION_BYTE = 6
    private const val VARIANT_BYTE = 8
    private val GROUP_ENDS = listOf(0, 8, 12, 16, 20, 32)

    fun generate(
        nowMs: Long = System.currentTimeMillis(),
        randomBytes: (Int) -> ByteArray = { Sodium.primitives.randomBytes(it) },
    ): String {
        val b = ByteArray(TIMESTAMP_BYTES + RANDOM_BYTES)
        for (i in 0 until TIMESTAMP_BYTES) {
            b[i] = (nowMs ushr (BITS_PER_BYTE * (TIMESTAMP_BYTES - 1 - i))).toByte()
        }
        randomBytes(RANDOM_BYTES).copyInto(b, TIMESTAMP_BYTES)
        b[VERSION_BYTE] = (VERSION_7 or (b[VERSION_BYTE].toInt() and LOW_NIBBLE)).toByte()
        b[VARIANT_BYTE] = (VARIANT_RFC or (b[VARIANT_BYTE].toInt() and LOW_SIX_BITS)).toByte()
        val hex = b.joinToString("") { "%02x".format(it) }
        // 8-4-4-4-12 hex digits.
        return GROUP_ENDS.zipWithNext { from, to -> hex.substring(from, to) }.joinToString("-")
    }
}

/** The id format of drafts, attachments and devices: a lower-case UUID 8-4-4-4-12, as the `.pdpkg` reader wants. */
internal object OutboxIds {
    private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    fun isId(text: String): Boolean = UUID.matches(text)
}
