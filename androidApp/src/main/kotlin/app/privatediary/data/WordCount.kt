package app.privatediary.data

/** Words for `entries.word_count`: runs of letters or digits (Markdown symbols are not words). */
fun wordCount(text: String): Int = WORD.findAll(text).count()

private val WORD = Regex("""[\p{L}\p{N}\p{M}]+""")
