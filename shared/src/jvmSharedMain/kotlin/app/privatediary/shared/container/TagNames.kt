package app.privatediary.shared.container

import java.text.Normalizer
import java.util.Locale

/**
 * Tag name rules shared by `.pdbak` (SPEC 7.1) and `.pdpkg` (SPEC 5.4), and the key that says when two names are the
 * same tag. The stored name keeps its first spelling character for character; only comparisons use [key].
 */
object TagNames {
    /** At most this many characters, counted after NFC. */
    const val MAX_CHARS: Int = 64

    /**
     * Longer than any spelling of [MAX_CHARS] characters: no character comes apart into more than four. Checked before
     * NFC, whose time grows with the square of a long run of combining marks: hours for one tag of a hostile file.
     */
    private const val MAX_RAW_CHARS = 4 * MAX_CHARS

    /** Control (Cc), format (Cf: zero-width, bidi overrides, BOM), line/paragraph separators, lone surrogates. */
    private val INVISIBLE = setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
        Character.SURROGATE,
    ).map { it.toInt() }.toSet()

    /**
     * The key two tag names are the same tag by: trimmed, NFC, then lower case with [Locale.ROOT]. "Đà Lạt", "đà lạt"
     * and their NFD forms share one key. The phone (phase 5d) matches incoming tags to its own with this key, never
     * with SQL `COLLATE NOCASE` (ASCII only). Input: any string; output: the key, never stored or shown.
     */
    fun key(name: String): String = Normalizer.normalize(name.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)

    /**
     * Whether [name], trimmed, is over [MAX_CHARS] characters after NFC. Nobody may type such a tag, on the phone or
     * the desktop. Quick for a text of any length.
     */
    fun tooLong(name: String): Boolean {
        val trimmed = name.trim()
        if (tooLongToCompare(trimmed)) return true
        val nfc = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        return nfc.codePointCount(0, nfc.length) > MAX_CHARS
    }

    /**
     * Whether [name] is over [MAX_RAW_CHARS] characters as written. The limit of a backup (SPEC 7.1): wider than
     * [tooLong], so that a tag typed before there was a limit is still restored, and tight enough to keep [key] quick.
     */
    internal fun tooLongToCompare(name: String): Boolean = name.codePointCount(0, name.length) > MAX_RAW_CHARS

    /**
     * Why [name] cannot be a tag, or null when it can. [name] must already be trimmed. Refused: empty, more than
     * [MAX_CHARS] characters after NFC, or holding a character of [INVISIBLE] (look-alike or reversed names).
     */
    internal fun problem(name: String): String? = when {
        name.isEmpty() -> "Empty tag"
        tooLongToCompare(name) -> TOO_LONG
        name.codePoints().anyMatch { Character.getType(it) in INVISIBLE } -> "Invisible character in a tag"
        tooLong(name) -> TOO_LONG
        else -> null
    }

    private const val TOO_LONG = "Tag too long"
}
