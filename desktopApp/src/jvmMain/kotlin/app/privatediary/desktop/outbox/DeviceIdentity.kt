package app.privatediary.desktop.outbox

import java.text.Normalizer

/**
 * The desktop's device identity (SPEC 5.1 step 2-3): a UUIDv7 [deviceId], the [name] shown on the phone when
 * pairing, and the public half of its static X25519 key pair. The secret half never leaves the encrypted
 * `outbox/index.bin` (SPEC 6.5). [publicKey] returns a copy.
 */
class DeviceIdentity(val deviceId: String, val name: String, publicKey: ByteArray) {
    private val pk = publicKey.copyOf()

    val publicKey: ByteArray get() = pk.copyOf()

    override fun toString(): String = "DeviceIdentity(deviceId=$deviceId)"
}

/** Device name rules: trimmed, 1 to [MAX_CHARS] characters after NFC, nothing invisible (as tag names, SPEC 5.4). */
object DeviceNames {
    const val MAX_CHARS: Int = 64

    /** Used when the computer reports no usable name. */
    const val FALLBACK: String = "PC"

    private val INVISIBLE = setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
        Character.SURROGATE,
    ).map { it.toInt() }.toSet()

    /** The trimmed name, or null when [name] breaks a rule. */
    fun normalize(name: String): String? {
        val trimmed = name.trim()
        val nfc = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        val ok = trimmed.isNotEmpty() &&
            nfc.codePointCount(0, nfc.length) <= MAX_CHARS &&
            trimmed.codePoints().noneMatch { Character.getType(it) in INVISIBLE }
        return trimmed.takeIf { ok }
    }

    /** The default name (SPEC 5.1 step 3): the computer name from `COMPUTERNAME`, else [FALLBACK]. */
    fun defaultName(env: Map<String, String> = System.getenv()): String =
        env["COMPUTERNAME"]?.let(::normalize) ?: FALLBACK
}
