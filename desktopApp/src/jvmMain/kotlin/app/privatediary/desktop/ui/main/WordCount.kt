package app.privatediary.desktop.ui.main

/**
 * Words of a draft for the counter (SPEC 5.2): runs of letters, digits or combining marks, as the phone counts
 * `entries.word_count` (androidApp `WordCount.kt`), so both show the same number.
 */
fun wordCount(text: String): Int = WORD.findAll(text).count()

private val WORD = Regex("""[\p{L}\p{N}\p{M}]+""")
