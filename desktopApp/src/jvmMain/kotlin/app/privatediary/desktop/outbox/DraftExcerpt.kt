package app.privatediary.desktop.outbox

/**
 * The excerpt of a draft shown in the outbox list (docs/design/desktop-ui.md section 5): the start of the body as
 * plain text, without Markdown marks (headings, quotes, list and task markers, emphasis, code, links keep their
 * text, images are dropped), on one line, at most [MAX_CHARS] characters (code points) plus "…". It lives in RAM
 * only, like the rest of the list.
 */
object DraftExcerpt {
    /** Longest excerpt, in code points, before the ellipsis. */
    const val MAX_CHARS: Int = 160

    /** Only this much of the body is looked at (a body can be 16 MiB). */
    private const val SCAN_CHARS = 4 * 1024
    private const val ELLIPSIS = "…"

    private val LINE_PREFIX = Regex("""^\s*(?:(?:#{1,6}|>)\s*)*(?:(?:[-*+]|\d{1,9}[.)])\s+)?(?:\[[ xX]]\s*)?""")
    private val IMAGE = Regex("""!\[[^\]]*]\([^)]*\)""")
    private val LINK = Regex("""\[([^\]]*)]\([^)]*\)""")
    private val MARKS = Regex("""\*+|~~|`+|(?<![\p{L}\p{N}])_+|_+(?![\p{L}\p{N}])""")
    private val SPACES = Regex("""\s+""")

    fun of(body: String): String {
        val head = if (body.length <= SCAN_CHARS) body else body.substring(0, safeEnd(body, SCAN_CHARS))
        val text = head.lineSequence()
            .map { LINE_PREFIX.replaceFirst(it, "") }
            .joinToString(" ")
            .replace(IMAGE, "")
            .replace(LINK, "$1")
            .replace(MARKS, "")
            .replace(SPACES, " ")
            .trim()
        val count = text.codePointCount(0, text.length)
        return if (count <= MAX_CHARS) text else text.substring(0, text.offsetByCodePoints(0, MAX_CHARS)) + ELLIPSIS
    }

    /** [limit], moved back one if it would split a surrogate pair. */
    private fun safeEnd(text: String, limit: Int): Int =
        if (Character.isLowSurrogate(text[limit]) && Character.isHighSurrogate(text[limit - 1])) limit - 1 else limit
}
