package app.privatediary.ui.timeline

/**
 * The excerpt of an entry on a timeline card (docs/design/android-ui.md section 5.3): the start of the body as plain
 * text, without Markdown marks, on one line, at most [MAX_CHARS] code points plus "…". The same rules as the
 * desktop's `DraftExcerpt`, so a draft reads the same on both apps.
 */
object PlainExcerpt {
    /** Longest excerpt, in code points, before the ellipsis. */
    const val MAX_CHARS: Int = 160

    /** Only this much of the text is looked at. */
    private const val SCAN_CHARS = 4 * 1024
    private const val ELLIPSIS = "…"

    private val LINE_PREFIX = Regex("""^\s*(?:(?:#{1,6}|>)\s*)*(?:(?:[-*+]|\d{1,9}[.)])\s+)?(?:\[[ xX]]\s*)?""")
    private val IMAGE = Regex("""!\[[^\]]*]\([^)]*\)""")
    private val LINK = Regex("""\[([^\]]*)]\([^)]*\)""")
    private val MARKS = Regex("""\*+|~~|`+|(?<![\p{L}\p{N}])_+|_+(?![\p{L}\p{N}])""")
    private val RULE = Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")
    private val SPACES = Regex("""\s+""")

    fun of(text: String): String {
        val head = if (text.length <= SCAN_CHARS) text else text.substring(0, safeEnd(text, SCAN_CHARS))
        val plain = head.lineSequence()
            .filterNot { RULE.matches(it) }
            .map { LINE_PREFIX.replaceFirst(it, "") }
            .joinToString(" ")
            .replace(IMAGE, "")
            .replace(LINK, "$1")
            .replace(MARKS, "")
            .replace(SPACES, " ")
            .trim()
        val count = plain.codePointCount(0, plain.length)
        return if (count <= MAX_CHARS) plain else plain.substring(0, plain.offsetByCodePoints(0, MAX_CHARS)) + ELLIPSIS
    }

    /** [limit], moved back one if it would split a surrogate pair. */
    private fun safeEnd(text: String, limit: Int): Int =
        if (Character.isLowSurrogate(text[limit]) && Character.isHighSurrogate(text[limit - 1])) limit - 1 else limit
}
